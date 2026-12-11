package rescate;

import jade.core.Agent;
import jade.core.behaviours.SimpleBehaviour;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Se ofrece a Santa, pide los destinos a Rudolph, navega y declara la entrega. Todo lo que cruza
 * con Santa pasa antes por el elfo. No toca DBA Lab hasta que Santa le da el runId.
 */
public class AgenteBuscador extends Agent {

    private static final Pattern RUN = Pattern.compile("runId=([\\w-]+)");

    @Override
    protected void setup() {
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
        private final ContextoRescate contexto = ContextoRescate.actual();
        private Estado estado = Estado.ESPERAR_CFP;
        private ACLMessage ultimoDeSanta;
        private ACLMessage ultimoDeRudolph;
        private boolean comprometido; // Santa ha aceptado y espera noticias
        private String runId;
        private String conversacionDestinos;
        private EntornoBuscador entorno;
        private Objetivo objetivo;
        private BucleNavegacion navegacion;

        @Override
        public void action() {
            try {
                switch (estado) {
                    case ESPERAR_CFP -> esperarCfp();
                    case ESPERAR_DECISION -> esperarDecision();
                    case PEDIR_DESTINO -> pedirDestino();
                    case ESPERAR_DESTINO -> esperarDestino();
                    case NAVEGAR -> block(); // Lo despierta el final de la navegación.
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
            traducir(ultimoDeSanta.getContent());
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
            String decision = traducir(ultimoDeSanta.getContent());
            if (!aceptado) {
                estado = decision.contains("retry=true") ? Estado.ESPERAR_CFP : Estado.FIN;
                return;
            }
            Matcher m = RUN.matcher(decision);
            if (!m.find()) throw new ErrorProtocolo("Santa no ha dado el runId: " + decision);
            runId = m.group(1);
            entorno = contexto.entornoBuscador().get();
            entorno.unirse(runId);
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
            navegacion =
                    new BucleNavegacion(
                            myAgent, entorno, contexto.politica().get(), this::finDelTramo);
            navegacion.setDelayMs(contexto.delayMs());
            addBehaviour(navegacion);
            estado = Estado.NAVEGAR;
        }

        private void finDelTramo() {
            estado = Estado.AVISAR_LLEGADA;
            restart();
        }

        private void avisarLlegada() throws ErrorProtocolo {
            if (!navegacion.haLlegado()) throw new ErrorProtocolo(navegacion.fallo());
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
                throw new ErrorProtocolo(traducir(despedida.getContent()));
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
            String finlandes = traducir(Idioma.GENERACION_Z.envolver(cuerpo));
            Conversacion.responder(myAgent, ultimoDeSanta, performativa, finlandes);
        }

        /** Cada traducción es una conversación FIPA Request con el elfo. */
        private String traducir(String texto) throws ErrorProtocolo {
            String conversacion = Conversacion.nuevoId("traduccion");
            Conversacion.iniciar(
                    myAgent,
                    ACLMessage.REQUEST,
                    Conversacion.ELFO,
                    FIPANames.InteractionProtocol.FIPA_REQUEST,
                    conversacion,
                    texto);
            return Conversacion.esperar(
                            myAgent,
                            Conversacion.de(Conversacion.ELFO, conversacion),
                            Conversacion.ESPERA_MS,
                            ACLMessage.INFORM)
                    .getContent();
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
