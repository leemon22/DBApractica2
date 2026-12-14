package rescate;

import base.BucleAgentico;

import grid.Direccion;
import grid.PoliticaGridMemoria;
import grid.SensoresGrid;

import jade.core.Agent;
import jade.core.behaviours.SimpleBehaviour;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;

/**
 * Se ofrece a Santa, pide los destinos a Rudolph, navega y declara la entrega. Todo lo que cruza
 * con Santa pasa antes por el elfo. No toca DBA Lab hasta que Santa le da el runId.
 */
public class AgenteBuscador extends Agent {

    // Entorno del buscador (se crea en setup si arranca con JADE) y pausa entre pasos
    private EntornoBuscador entorno;
    private final long delayMs;
    private final Traductor traductor = new Traductor(this);

    /** Constructor sin argumentos para instanciación estándar de JADE con pausa por defecto. */
    public AgenteBuscador() {
        this(null, BucleAgentico.DELAY_PREDETERMINADO_MS);
    }

    /** Constructor con inyección de entorno y pausa configurable para pruebas locales. */
    public AgenteBuscador(EntornoBuscador entorno, long delayMs) {
        this.entorno = entorno;
        this.delayMs = delayMs;
    }

    /** Inicializa el entorno del buscador si falta y registra su único comportamiento. */
    @Override
    protected void setup() {
        if (entorno == null) {
            try {
                entorno = LaboratorioDba.desdeConfiguracion().entornoBuscador();
            } catch (Exception e) {
                System.err.println("Buscador no pudo iniciar el entorno: " + e.getMessage());
                doDelete();
                return;
            }
        }
        addBehaviour(new Protocolo());
    }

    private enum Estado {
        ESPERAR_CFP,
        ESPERAR_DECISION,
        PEDIR_DESTINO,
        ESPERAR_DESTINO,
        NAVEGAR,
        AVISAR_LLEGADA,
        ESPERAR_DESPEDIDA,
        FIN
    }

    private final class Protocolo extends SimpleBehaviour {
        private Estado estado = Estado.ESPERAR_CFP;
        private ACLMessage ultimoDeSanta;
        private ACLMessage ultimoDeRudolph;
        private boolean comprometido; // Santa ha aceptado y espera noticias
        private String runId;
        private String conversacionDestinos;
        private Objetivo objetivo;
        // Navegación con memoria del mapa: lo percibido en un tramo sirve para los siguientes
        private final PoliticaGridMemoria politica = new PoliticaGridMemoria();

        @Override
        public void action() {
            try {
                switch (estado) {
                    case ESPERAR_CFP -> esperarCfp();
                    case ESPERAR_DECISION -> esperarDecision();
                    case PEDIR_DESTINO -> pedirDestino();
                    case ESPERAR_DESTINO -> esperarDestino();
                    case NAVEGAR -> navegarPaso();
                    case AVISAR_LLEGADA -> avisarLlegada();
                    case ESPERAR_DESPEDIDA -> esperarDespedida();
                    case FIN -> {}
                }
            } catch (Exception e) {
                abandonar(e.getMessage());
            }
        }

        private void esperarCfp() throws ErrorProtocolo {
            ultimoDeSanta =
                    Conversacion.esperar(
                            myAgent,
                            Conversacion.de(Conversacion.SANTA),
                            Conversacion.ESPERA_MS,
                            ACLMessage.CFP);
            traductor.entender(ultimoDeSanta);
            responderASanta(ACLMessage.PROPOSE, "I volunteer.");
            estado = Estado.ESPERAR_DECISION;
        }

        private void esperarDecision() throws Exception {
            ultimoDeSanta =
                    Conversacion.esperar(
                            myAgent,
                            Conversacion.de(
                                    Conversacion.SANTA, ultimoDeSanta.getConversationId()),
                            Conversacion.ESPERA_MS,
                            ACLMessage.ACCEPT_PROPOSAL,
                            ACLMessage.REJECT_PROPOSAL);
            boolean aceptado = ultimoDeSanta.getPerformative() == ACLMessage.ACCEPT_PROPOSAL;
            comprometido = aceptado;
            String decision = traductor.entender(ultimoDeSanta);
            if (!aceptado) {
                estado = decision.contains("retry=true") ? Estado.ESPERAR_CFP : Estado.FIN;
                return;
            }
            runId =
                    Conversacion.leerRunId(decision)
                            .orElseThrow(() -> new ErrorProtocolo("Falta el runId: " + decision));
            entorno.unirse(runId);
            politica.olvidarMapa(); // otro run: lo aprendido antes no se da por bueno
            estado = Estado.PEDIR_DESTINO;
        }

        private void pedirDestino() throws ErrorProtocolo {
            conversacionDestinos = Conversacion.nuevoId("destinos");
            Conversacion.iniciar(
                    myAgent,
                    ACLMessage.REQUEST,
                    Conversacion.RUDOLPH,
                    FIPANames.InteractionProtocol.FIPA_REQUEST,
                    conversacionDestinos,
                    "runId=" + runId);
            ACLMessage respuesta =
                    Conversacion.esperar(
                            myAgent,
                            Conversacion.de(Conversacion.RUDOLPH, conversacionDestinos),
                            Conversacion.ESPERA_MS,
                            ACLMessage.AGREE,
                            ACLMessage.REFUSE);
            if (respuesta.getPerformative() == ACLMessage.REFUSE)
                throw new ErrorProtocolo("Rudolph se niega: " + respuesta.getContent());
            estado = Estado.ESPERAR_DESTINO;
        }

        private void esperarDestino() throws ErrorProtocolo {
            ultimoDeRudolph =
                    Conversacion.esperar(
                            myAgent,
                            Conversacion.de(Conversacion.RUDOLPH, conversacionDestinos),
                            Conversacion.ESPERA_MS,
                            ACLMessage.INFORM,
                            ACLMessage.FAILURE);
            if (ultimoDeRudolph.getPerformative() == ACLMessage.FAILURE)
                throw new ErrorProtocolo("Rudolph: " + ultimoDeRudolph.getContent());
            objetivo = Objetivo.deContenido(ultimoDeRudolph.getContent());
            entorno.fijarObjetivo(objetivo.posicion());
            politica.reiniciar(); // descarta el plan anterior, conserva el mapa conocido
            estado = Estado.NAVEGAR;
        }

        /**
         * Ejecuta un único ciclo percepción-decisión-acción hacia el destino actual. Cuando los
         * sensores confirman la llegada oficial, pasa a avisar a Rudolph o a Santa.
         */
        private void navegarPaso() throws Exception {
            if (!entorno.isActivo()) throw new ErrorProtocolo("El run ya no está activo");
            SensoresGrid sensores = entorno.leerSensores();
            if (!entorno.isActivo()) throw new ErrorProtocolo("El run ya no está activo");
            if (sensores.enObjetivo()) {
                estado = Estado.AVISAR_LLEGADA;
                return;
            }
            Direccion accion = politica.aplicar(sensores);
            entorno.ejecutarAccion(accion);
            if (!entorno.isActivo()) throw new ErrorProtocolo("El run ya no está activo");
            if (delayMs > 0) Thread.sleep(delayMs);
        }

        private void avisarLlegada() throws ErrorProtocolo {
            if (objetivo.tipo() == Objetivo.Tipo.REINDEER) {
                Conversacion.responder(
                        myAgent,
                        ultimoDeRudolph,
                        ACLMessage.INFORM,
                        "arrived id=" + objetivo.id());
                estado = Estado.ESPERAR_DESTINO;
            } else {
                responderASanta(
                        ACLMessage.INFORM, "All reindeer delivered runId=" + runId + ".");
                comprometido = false;
                estado = Estado.ESPERAR_DESPEDIDA;
            }
        }

        private void esperarDespedida() throws ErrorProtocolo {
            ACLMessage despedida =
                    Conversacion.esperar(
                            myAgent,
                            Conversacion.de(
                                    Conversacion.SANTA, ultimoDeSanta.getConversationId()),
                            Conversacion.ESPERA_MS,
                            ACLMessage.INFORM,
                            ACLMessage.FAILURE);
            if (despedida.getPerformative() == ACLMessage.FAILURE)
                throw new ErrorProtocolo(traductor.entender(despedida));
            // HoHoHo! se entiende sin el elfo.
            if (!AgenteSanta.DESPEDIDA.equals(despedida.getContent()))
                throw new ErrorProtocolo("Despedida inesperada: " + despedida.getContent());
            System.out.println("Misión cumplida.");
            estado = Estado.FIN;
        }

        /** Si Santa cuenta con el buscador, se le avisa para que cierre el run. */
        private void abandonar(String motivo) {
            System.err.println("El buscador abandona: " + motivo);
            estado = Estado.FIN;
            if (!comprometido) return;
            comprometido = false;
            try {
                responderASanta(ACLMessage.FAILURE, "Mission failed runId=" + runId + ".");
            } catch (ErrorProtocolo sinElfo) {
                Conversacion.responder(myAgent, ultimoDeSanta, ACLMessage.FAILURE, null);
            }
        }

        private void responderASanta(int performativa, String cuerpo) throws ErrorProtocolo {
            Conversacion.responder(
                    myAgent, ultimoDeSanta, performativa, traductor.paraSanta(cuerpo));
        }

        @Override
        public boolean done() {
            return estado == Estado.FIN;
        }

        @Override
        public int onEnd() {
            doDelete();
            return 0;
        }
    }
}
