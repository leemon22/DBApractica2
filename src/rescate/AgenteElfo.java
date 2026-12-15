package rescate;

import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

/** Traduce lo que le pide el buscador. No se conecta a DBA Lab. */
public class AgenteElfo extends Agent {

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

    private void atender(ACLMessage peticion) {
        Idioma.traducir(peticion.getContent())
                .ifPresentOrElse(
                        traduccion ->
                                Conversacion.responder(
                                        this, peticion, ACLMessage.INFORM, traduccion),
                        () -> Conversacion.noEntendido(this, peticion));
    }
}
