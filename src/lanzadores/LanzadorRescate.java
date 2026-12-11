package lanzadores;

import jade.core.Profile;
import jade.core.ProfileImpl;
import jade.core.Runtime;
import jade.wrapper.AgentContainer;
import jade.wrapper.AgentController;
import jade.wrapper.StaleProxyException;

import rescate.AgenteBuscador;
import rescate.AgenteElfo;
import rescate.AgenteRudolph;
import rescate.AgenteSanta;
import rescate.ContextoRescate;
import rescate.Conversacion;

/**
 * Arranca los cuatro agentes del rescate. Falta el main: se añade cuando la capa de DBA Lab
 * implemente LaboratorioSanta, LaboratorioRudolph y EntornoBuscador.
 */
public class LanzadorRescate {

    private LanzadorRescate() {}

    /** Arranca la misión y bloquea hasta que terminan Santa y el buscador. */
    public static void ejecutar(ContextoRescate contexto) throws Exception {
        ContextoRescate.instalar(contexto);
        Profile perfil = new ProfileImpl();
        perfil.setParameter(Profile.GUI, "false");
        perfil.setParameter(Profile.MAIN_PORT, System.getProperty("dba.jade.port", "1099"));
        AgentContainer contenedor = Runtime.instance().createMainContainer(perfil);
        if (contenedor == null)
            throw new IllegalStateException("No se pudo iniciar JADE; comprueba el puerto");
        try {
            // Santa va la última: su CFP tiene que encontrar ya a los demás.
            arrancar(contenedor, Conversacion.ELFO, AgenteElfo.class);
            arrancar(contenedor, Conversacion.RUDOLPH, AgenteRudolph.class);
            AgentController buscador =
                    arrancar(contenedor, Conversacion.BUSCADOR, AgenteBuscador.class);
            AgentController santa = arrancar(contenedor, Conversacion.SANTA, AgenteSanta.class);
            esperarFin(buscador);
            esperarFin(santa);
        } finally {
            contenedor.kill();
        }
    }

    private static AgentController arrancar(
            AgentContainer contenedor, String nombre, Class<?> clase) throws StaleProxyException {
        AgentController agente = contenedor.createNewAgent(nombre, clase.getName(), null);
        agente.start();
        return agente;
    }

    /** getState() lanza StaleProxyException cuando el agente ya no existe. */
    private static void esperarFin(AgentController agente) throws InterruptedException {
        try {
            while (true) {
                agente.getState();
                Thread.sleep(100);
            }
        } catch (StaleProxyException terminado) {
            // Es lo que se esperaba.
        }
    }
}
