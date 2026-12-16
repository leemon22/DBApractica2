package rescate;

import base.Configuracion;
import base.EstadoControl;

import jade.core.Agent;
import jade.core.behaviours.SimpleBehaviour;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;

/**
 * Inicia el Contract Net: busca voluntario, crea y valida el run, y al final comprueba la entrega.
 * Es el dueño del run, así que es quien lo cierra si la misión se abandona.
 *
 * <p>Su único comportamiento es una máquina de estados: cada llamada a {@code action()} ejecuta el
 * método del estado actual, que decide el estado siguiente.
 */
public class AgenteSanta extends Agent {

    public static final String DESPEDIDA = "HoHoHo!";
    private static final String ENTREGADO = "RESCUE_DELIVERED";
    private static final String RECHAZADO = "RESCUE_CANDIDATE_REJECTED";
    private static final String ERROR_LAB = "LAB_ERROR";

    /** Candidaturas que se prueban si el sorteo rechaza al buscador. */
    static final int MAX_INTENTOS = 20;

    // Adaptador del laboratorio y reto asignado (se crean en setup si arranca con JADE)
    private LaboratorioSanta lab;
    private long retoId;
    // Run en curso, y si hay que cerrarlo en caso de abandonar
    private String runId;
    private boolean runAbierto;

    // Estática porque el lanzador la consulta cuando el agente ya ha terminado
    private static volatile boolean misionCumplida;

    /** Indica si DBA Lab confirmó la entrega en la última misión lanzada. */
    public static boolean isMisionCumplida() {
        return misionCumplida;
    }

    /** Constructor sin argumentos para instanciación estándar de JADE. */
    public AgenteSanta() {}

    /** Constructor con inyección de laboratorio y reto, pensado para pruebas locales. */
    public AgenteSanta(LaboratorioSanta lab, long retoId) {
        this.lab = lab;
        this.retoId = retoId;
    }

    /** Inicializa el entorno de Santa si falta y registra su único comportamiento. */
    @Override
    protected void setup() {
        misionCumplida = false;
        if (lab == null) {
            try {
                Configuracion config = new Configuracion();
                retoId = LaboratorioDba.resolverReto(config);
                lab = new LaboratorioDba(new ClienteRescate(config), retoId);
            } catch (Exception e) {
                System.err.println("Santa no pudo iniciar el entorno: " + e.getMessage());
                doDelete();
                return;
            }
        }
        addBehaviour(new Mision());
    }

    /** Al terminar el agente, cierra el run si ha quedado abierto: solo se permite uno activo. */
    @Override
    protected void takeDown() {
        if (!runAbierto) return;
        try {
            lab.cerrarRun(runId);
        } catch (Exception e) {
            System.err.println("Santa no ha podido cerrar el run: " + e.getMessage());
        }
    }

    /** Fases de la misión, en el orden en que se recorren. */
    private enum Estado {
        BUSCAR_VOLUNTARIO, // toca enviar un CFP
        ESPERAR_PROPUESTA, // CFP enviado: falta la respuesta del buscador
        ESPERAR_ENTREGA, // buscador aceptado: está recorriendo el mapa
        FIN
    }

    /** Protocolo completo de Santa con el buscador. */
    private final class Mision extends SimpleBehaviour {
        private Estado estado = Estado.BUSCAR_VOLUNTARIO;
        private String conversacion;
        private int intento;

        /** Ejecuta el estado actual. */
        @Override
        public void action() {
            try {
                switch (estado) {
                    case BUSCAR_VOLUNTARIO -> buscarVoluntario();
                    case ESPERAR_PROPUESTA -> esperarPropuesta();
                    case ESPERAR_ENTREGA -> esperarEntrega();
                    case FIN -> {}
                }
            } catch (ErrorProtocolo e) {
                System.err.println("Santa: " + e.getMessage());
                estado = Estado.FIN;
            }
        }

        /** Abre una conversación nueva con un CFP. Cada intento usa su propia conversación. */
        private void buscarVoluntario() {
            intento++;
            conversacion = Conversacion.nuevoId("mision");
            Conversacion.iniciar(
                    myAgent,
                    ACLMessage.CFP,
                    Conversacion.BUSCADOR,
                    FIPANames.InteractionProtocol.FIPA_CONTRACT_NET,
                    conversacion,
                    Idioma.DE_SANTA.envolver("Looking for a volunteer."));
            estado = Estado.ESPERAR_PROPUESTA;
        }

        /** Con el PROPOSE del buscador, crea el run, valida la candidatura y comunica la decisión. */
        private void esperarPropuesta() throws ErrorProtocolo {
            ACLMessage propuesta =
                    Conversacion.esperar(
                            myAgent,
                            Conversacion.de(Conversacion.BUSCADOR, conversacion),
                            Conversacion.ESPERA_MS,
                            ACLMessage.PROPOSE,
                            ACLMessage.REFUSE);
            if (propuesta.getPerformative() == ACLMessage.REFUSE) {
                estado = Estado.FIN;
                return;
            }
            exigirFinlandes(propuesta);
            try {
                EstadoControl control = validarCandidato();
                if (control.isActivo()) aceptar(propuesta);
                else rechazar(propuesta, control.motivo().orElse("UNKNOWN"));
            } catch (Exception e) {
                System.err.println("Santa no ha podido validar: " + e.getMessage());
                rechazar(propuesta, ERROR_LAB);
            }
        }

        /** Crea el run y hace el sorteo de DBA Lab. Si lo supera, el run queda activo. */
        private EstadoControl validarCandidato() throws Exception {
            runId = lab.crearRun(retoId).runId();
            runAbierto = true;
            EstadoControl control = lab.validar(runId);
            runAbierto = control.isActivo();
            return control;
        }

        /** ACCEPT_PROPOSAL con el runId que usarán el buscador y Rudolph. */
        private void aceptar(ACLMessage propuesta) {
            Conversacion.responder(
                    myAgent,
                    propuesta,
                    ACLMessage.ACCEPT_PROPOSAL,
                    Idioma.DE_SANTA.envolver("Accepted runId=" + runId + "."));
            estado = Estado.ESPERAR_ENTREGA;
        }

        /** REJECT_PROPOSAL. Solo el sorteo merece otro intento; un error del laboratorio no. */
        private void rechazar(ACLMessage propuesta, String motivo) {
            boolean reintentar = RECHAZADO.equals(motivo) && intento < MAX_INTENTOS;
            Conversacion.responder(
                    myAgent,
                    propuesta,
                    ACLMessage.REJECT_PROPOSAL,
                    Idioma.DE_SANTA.envolver(
                            "Rejected reason=" + motivo + " retry=" + reintentar + "."));
            estado = reintentar ? Estado.BUSCAR_VOLUNTARIO : Estado.FIN;
        }

        /** El recorrido puede durar horas: aquí se espera sin límite. */
        private void esperarEntrega() throws ErrorProtocolo {
            ACLMessage aviso =
                    Conversacion.esperar(
                            myAgent,
                            Conversacion.de(Conversacion.BUSCADOR, conversacion),
                            0,
                            ACLMessage.INFORM,
                            ACLMessage.FAILURE);
            estado = Estado.FIN;
            if (aviso.getPerformative() == ACLMessage.FAILURE) return; // takeDown cierra el run
            exigirFinlandes(aviso);

            comprobarEntrega(aviso);
        }

        /** Pide a DBA Lab que compruebe la entrega y responde HoHoHo! o FAILURE. */
        private void comprobarEntrega(ACLMessage aviso) {
            boolean entregado = false;
            String motivo;
            try {
                EstadoControl control = lab.entregar(runId);
                runAbierto = control.isActivo();
                motivo = control.motivo().orElse("UNKNOWN");
                entregado =
                        control.runStatus() == EstadoControl.RunStatus.SUCCEEDED
                                && ENTREGADO.equals(motivo);
            } catch (Exception e) {
                System.err.println("Santa no ha podido comprobar la entrega: " + e.getMessage());
                motivo = ERROR_LAB;
            }
            misionCumplida = entregado;
            if (entregado) {
                Conversacion.responder(myAgent, aviso, ACLMessage.INFORM, DESPEDIDA);
            } else {
                Conversacion.responder(
                        myAgent,
                        aviso,
                        ACLMessage.FAILURE,
                        Idioma.DE_SANTA.envolver("Not delivered reason=" + motivo + "."));
            }
        }

        /** Santa solo entiende los mensajes que han pasado por el elfo. */
        private void exigirFinlandes(ACLMessage mensaje) throws ErrorProtocolo {
            if (Idioma.PARA_SANTA.cuerpo(mensaje.getContent()).isEmpty()) {
                Conversacion.noEntendido(myAgent, mensaje);
                throw new ErrorProtocolo("No entiendo: " + mensaje.getContent());
            }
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
