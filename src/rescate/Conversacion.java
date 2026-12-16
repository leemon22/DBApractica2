package rescate;

import jade.core.AID;
import jade.core.Agent;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Envío y recepción de mensajes FIPA ACL. Todos los agentes pasan por aquí, así que las normas del
 * protocolo están en un solo sitio: {@link #iniciar} abre una conversación, {@link #responder}
 * contesta con createReply y {@link #esperar} comprueba emisor, conversación y performativa.
 */
public final class Conversacion {

    public static final String SANTA = "santa";
    public static final String BUSCADOR = "buscador";
    public static final String RUDOLPH = "rudolph";
    public static final String ELFO = "elfo";

    /** Margen para una respuesta. Supera lo que tarda el cliente en rendirse ante un corte de red. */
    public static final long ESPERA_MS = 300_000;

    private static final Pattern RUN = Pattern.compile("runId=([\\w-]+)");
    private static final AtomicLong CONTADOR = new AtomicLong();

    private Conversacion() {}

    /** Identificador único, para no mezclar conversaciones. */
    public static String nuevoId(String prefijo) {
        return prefijo + "-" + CONTADOR.incrementAndGet();
    }

    /** Busca runId=... en el contenido de un mensaje. */
    public static Optional<String> leerRunId(String contenido) {
        Matcher m = RUN.matcher(contenido == null ? "" : contenido);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    /** Primer mensaje de una conversación: destinatario y performativa explícitos. */
    public static void iniciar(
            Agent emisor,
            int performativa,
            String receptor,
            String protocolo,
            String conversacion,
            String contenido) {
        ACLMessage mensaje = new ACLMessage(performativa);
        mensaje.addReceiver(new AID(receptor, AID.ISLOCALNAME));
        mensaje.setProtocol(protocolo);
        mensaje.setConversationId(conversacion);
        mensaje.setContent(contenido);
        enviar(emisor, mensaje);
    }

    /** Cualquier otro mensaje: siempre con createReply, para seguir en la misma conversación. */
    public static void responder(
            Agent emisor, ACLMessage recibido, int performativa, String contenido) {
        ACLMessage respuesta = recibido.createReply(performativa);
        respuesta.setContent(contenido);
        enviar(emisor, respuesta);
    }

    /** Solo mensajes de ese agente y de esa conversación. */
    public static MessageTemplate de(String emisor, String conversacion) {
        return MessageTemplate.and(
                de(emisor), MessageTemplate.MatchConversationId(conversacion));
    }

    /** Cualquier mensaje de ese agente; para cuando la conversación aún no se conoce. */
    public static MessageTemplate de(String emisor) {
        return MessageTemplate.MatchSender(new AID(emisor, AID.ISLOCALNAME));
    }

    /**
     * Bloquea al agente hasta recibir un mensaje con una de las performativas indicadas.
     *
     * @param esperaMs tiempo máximo; 0 espera sin límite
     * @throws ErrorProtocolo si no llega o si la performativa no es la que toca
     */
    public static ACLMessage esperar(
            Agent agente, MessageTemplate plantilla, long esperaMs, int... performativas)
            throws ErrorProtocolo {
        ACLMessage mensaje =
                esperaMs > 0
                        ? agente.blockingReceive(plantilla, esperaMs)
                        : agente.blockingReceive(plantilla);
        if (mensaje == null) throw new ErrorProtocolo("No ha llegado la respuesta esperada");
        for (int performativa : performativas) {
            if (mensaje.getPerformative() == performativa) return mensaje;
        }
        noEntendido(agente, mensaje);
        throw new ErrorProtocolo(
                "Mensaje inesperado: "
                        + ACLMessage.getPerformative(mensaje.getPerformative())
                        + " "
                        + mensaje.getContent());
    }

    /** NOT_UNDERSTOOD, salvo a otro aviso de error: evita que dos agentes se contesten sin fin. */
    public static void noEntendido(Agent agente, ACLMessage mensaje) {
        int performativa = mensaje.getPerformative();
        if (performativa != ACLMessage.NOT_UNDERSTOOD && performativa != ACLMessage.FAILURE) {
            responder(agente, mensaje, ACLMessage.NOT_UNDERSTOOD, mensaje.getContent());
        }
    }

    /** Envía el mensaje y lo muestra por consola, para seguir la traza del protocolo. */
    private static void enviar(Agent emisor, ACLMessage mensaje) {
        mensaje.setReplyWith(nuevoId(emisor.getLocalName()));
        String receptor = ((AID) mensaje.getAllReceiver().next()).getLocalName();
        System.out.printf(
                "[%s -> %s] %s (%s) %s%n",
                emisor.getLocalName(),
                receptor,
                ACLMessage.getPerformative(mensaje.getPerformative()),
                mensaje.getConversationId(),
                mensaje.getContent() == null ? "" : mensaje.getContent());
        emisor.send(mensaje);
    }
}
