package rescate;

import jade.core.Agent;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;

/** Lado del buscador en las conversaciones con el elfo. Cada traducción es un FIPA Request. */
final class Traductor {

    private final Agent agente;

    Traductor(Agent agente) {
        this.agente = agente;
    }

    /** Traduce un mensaje de Santa al habla del buscador. */
    String entender(ACLMessage deSanta) throws ErrorProtocolo {
        return traducir(deSanta.getContent());
    }

    /** Convierte lo que quiere decir el buscador en un texto que Santa entiende. */
    String paraSanta(String cuerpo) throws ErrorProtocolo {
        return traducir(Idioma.GENERACION_Z.envolver(cuerpo));
    }

    /** REQUEST al elfo con el texto y espera del INFORM con la traducción. */
    private String traducir(String texto) throws ErrorProtocolo {
        String conversacion = Conversacion.nuevoId("traduccion");
        Conversacion.iniciar(
                agente,
                ACLMessage.REQUEST,
                Conversacion.ELFO,
                FIPANames.InteractionProtocol.FIPA_REQUEST,
                conversacion,
                texto);
        ACLMessage traduccion =
                Conversacion.esperar(
                        agente,
                        Conversacion.de(Conversacion.ELFO, conversacion),
                        Conversacion.ESPERA_MS,
                        ACLMessage.INFORM);
        return traduccion.getContent();
    }
}
