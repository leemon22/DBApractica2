package rescate;

import jade.core.Agent;
import jade.core.behaviours.SimpleBehaviour;
import jade.lang.acl.ACLMessage;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Da al buscador un destino cada vez. El REQUEST inicial trae el runId; cada INFORM de llegada se
 * confirma en DBA Lab y se contesta con el destino siguiente, hasta la cabaña.
 */
public class AgenteRudolph extends Agent {

    private static final Pattern LLEGADA = Pattern.compile("arrived id=(\\d+)");

    // Adaptador de DBA Lab para el rol RUDOLPH (se crea en setup si arranca con JADE)
    private LaboratorioRudolph lab;

    /** Constructor sin argumentos para instanciación estándar de JADE. */
    public AgenteRudolph() {}

    /** Constructor con inyección de laboratorio para pruebas locales. */
    public AgenteRudolph(LaboratorioRudolph lab) {
        this.lab = lab;
    }

    /** Inicializa el entorno de Rudolph si falta y registra su único comportamiento. */
    @Override
    protected void setup() {
        if (lab == null) {
            try {
                lab = LaboratorioDba.desdeConfiguracion();
            } catch (Exception e) {
                System.err.println("Rudolph no pudo iniciar el entorno: " + e.getMessage());
                doDelete();
                return;
            }
        }
        addBehaviour(new Guia());
    }

    private enum Estado {
        ESPERAR_PETICION,
        ESPERAR_LLEGADA,
        FIN
    }

    private final class Guia extends SimpleBehaviour {
        private Estado estado = Estado.ESPERAR_PETICION;
        private String conversacion;
        private String runId;
        private Objetivo objetivo;

        @Override
        public void action() {
            try {
                switch (estado) {
                    case ESPERAR_PETICION -> atenderPeticion();
                    case ESPERAR_LLEGADA -> atenderLlegada();
                    case FIN -> {}
                }
            } catch (ErrorProtocolo e) {
                System.err.println("Rudolph: " + e.getMessage());
                estado = Estado.FIN;
            }
        }

        private void atenderPeticion() throws ErrorProtocolo {
            ACLMessage peticion =
                    Conversacion.esperar(
                            myAgent, Conversacion.de(Conversacion.BUSCADOR), 0, ACLMessage.REQUEST);
            runId = Conversacion.leerRunId(peticion.getContent()).orElse(null);
            if (runId == null) {
                Conversacion.responder(myAgent, peticion, ACLMessage.REFUSE, "Falta el runId");
                return;
            }
            conversacion = peticion.getConversationId();
            Conversacion.responder(myAgent, peticion, ACLMessage.AGREE, peticion.getContent());
            comunicarObjetivo(peticion, () -> lab.primerObjetivo(runId));
        }

        private void atenderLlegada() throws ErrorProtocolo {
            ACLMessage llegada =
                    Conversacion.esperar(
                            myAgent,
                            Conversacion.de(Conversacion.BUSCADOR, conversacion),
                            0,
                            ACLMessage.INFORM);
            Matcher m = LLEGADA.matcher(String.valueOf(llegada.getContent()));
            // Confirmar un reno que no toca haría fracasar el run: se comprueba antes.
            if (!m.matches() || Integer.parseInt(m.group(1)) != objetivo.id()) {
                Conversacion.responder(
                        myAgent,
                        llegada,
                        ACLMessage.FAILURE,
                        "Se esperaba el reno " + objetivo.id());
                estado = Estado.FIN;
                return;
            }
            comunicarObjetivo(llegada, () -> lab.confirmarRecogida(runId, objetivo.id()));
        }

        private void comunicarObjetivo(ACLMessage mensaje, Consulta consulta) {
            try {
                objetivo = consulta.hacer();
                Conversacion.responder(myAgent, mensaje, ACLMessage.INFORM, objetivo.aContenido());
                // Avanzar después de la cabaña cierra el run: no se escuchan más llegadas.
                estado =
                        objetivo.tipo() == Objetivo.Tipo.CABIN
                                ? Estado.FIN
                                : Estado.ESPERAR_LLEGADA;
            } catch (Exception e) {
                Conversacion.responder(myAgent, mensaje, ACLMessage.FAILURE, e.getMessage());
                estado = Estado.FIN;
            }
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

    private interface Consulta {
        Objetivo hacer() throws Exception;
    }
}
