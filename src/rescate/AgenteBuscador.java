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
 *
 * <p>Su único comportamiento es una máquina de estados: cada llamada a {@code action()} ejecuta el
 * método del estado actual, que hace una sola cosa y decide el estado siguiente.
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

    /** Fases de la misión, en el orden en que se recorren. */
    private enum Estado {
        ESPERAR_CFP, // Santa todavía no ha pedido voluntarios
        ESPERAR_DECISION, // se ha ofrecido y Santa está validando la candidatura
        PEDIR_DESTINO, // aceptado: toca dar el runId a Rudolph
        ESPERAR_DESTINO, // Rudolph está consultando el siguiente destino
        NAVEGAR, // en camino: un movimiento por cada action()
        AVISAR_LLEGADA, // ha llegado a un reno o a la cabaña
        ESPERAR_DESPEDIDA, // entrega declarada: falta el HoHoHo!
        FIN
    }

    /** Protocolo completo del buscador con Santa, el elfo y Rudolph. */
    private final class Protocolo extends SimpleBehaviour {
        private Estado estado = Estado.ESPERAR_CFP;
        // Últimos mensajes recibidos: se responde a ellos con createReply
        private ACLMessage ultimoDeSanta;
        private ACLMessage ultimoDeRudolph;
        private boolean comprometido; // Santa ha aceptado y espera noticias
        private String runId;
        private String conversacionDestinos;
        private Objetivo objetivo;
        // Comparte el mapa con el entorno: la política anota y el entorno evita releer bumpers
        private final PoliticaGridMemoria politica = new PoliticaGridMemoria(entorno.getMapa());

        /** Ejecuta el estado actual. Cualquier error termina la misión avisando a Santa. */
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

        /** CFP de Santa: lo entiende con ayuda del elfo y se ofrece con PROPOSE. */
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

        /**
         * ACCEPT_PROPOSAL: se une al run que indica Santa. REJECT_PROPOSAL: espera otro CFP si
         * Santa va a repetir el intento; si no, termina.
         */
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
            estado = Estado.PEDIR_DESTINO;
        }

        /** REQUEST a Rudolph con el runId; Rudolph se compromete con AGREE o se niega con REFUSE. */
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

        /** INFORM de Rudolph con el siguiente reno o la cabaña. */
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
            politica.reiniciar(); // otro destino: el plan anterior no sirve, el mapa sí
            estado = Estado.NAVEGAR;
        }

        /**
         * Bucle agéntico: cada llamada es un ciclo de percibir, decidir y actuar, con una pausa al
         * final para no saturar DBA Lab. Termina cuando los sensores confirman la llegada.
         */
        private void navegarPaso() throws Exception {
            if (!entorno.isActivo()) throw new ErrorProtocolo("El run ya no está activo");

            // 1. Percibir
            SensoresGrid sensores = entorno.leerSensores();
            if (!entorno.isActivo()) throw new ErrorProtocolo("El run ya no está activo");
            if (sensores.enObjetivo()) {
                estado = Estado.AVISAR_LLEGADA;
                return;
            }

            // 2. Decidir
            Direccion accion = politica.aplicar(sensores);

            // 3. Actuar
            entorno.ejecutarAccion(accion);
            if (!entorno.isActivo()) throw new ErrorProtocolo("El run ya no está activo");

            // 4. Esperar
            if (delayMs > 0) Thread.sleep(delayMs);
        }

        /** En un reno avisa a Rudolph, que dará otro destino; en la cabaña, a Santa. */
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

        /** Santa confirma la entrega con HoHoHo! o comunica el fallo. */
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

        /** Traduce el texto con el elfo y responde a Santa en su misma conversación. */
        private void responderASanta(int performativa, String cuerpo) throws ErrorProtocolo {
            Conversacion.responder(
                    myAgent, ultimoDeSanta, performativa, traductor.paraSanta(cuerpo));
        }

        @Override
        public boolean done() {
            return estado == Estado.FIN;
        }

        /** Al acabar el protocolo, el agente termina. */
        @Override
        public int onEnd() {
            doDelete();
            return 0;
        }
    }
}
