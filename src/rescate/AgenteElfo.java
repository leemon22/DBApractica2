package rescate;

import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

/**
 * Traduce lo que le pide el buscador, en cualquiera de los dos sentidos. Atiende peticiones sin fin,
 * hasta que se cierra JADE. No se conecta a DBA Lab.
 */
public class AgenteElfo extends Agent {

    /** Registra un comportamiento cíclico que espera un REQUEST y lo atiende. */
    @Override
    protected void setup() {
        addBehaviour(
                new CyclicBehaviour(this) {
                    @Override
                    public void action() {
                        atender(blockingReceive(MessageTemplate.MatchPerformative(ACLMessage.REQUEST)));
                    }
                });
    }

    /** Responde INFORM con la traducción, o NOT_UNDERSTOOD si el texto no tiene un formato válido. */
    private void atender(ACLMessage peticion) {
        Idioma.traducir(peticion.getContent())
                .ifPresentOrElse(
                        traduccion ->
                                Conversacion.responder(
                                        this, peticion, ACLMessage.INFORM, traduccion),
                        () -> Conversacion.noEntendido(this, peticion));
    }
}
