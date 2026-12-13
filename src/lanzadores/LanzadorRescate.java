package lanzadores;

import jade.core.Agent;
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
import rescate.Conversacion;

/** Arranca los cuatro agentes del rescate. Uso: LanzadorRescate [20|21|22]. */
public class LanzadorRescate {

    private LanzadorRescate() {}

    /** El mapa se indica como argumento o en DBA_CHALLENGE_ID. */
    public static void main(String[] args) {
        int salida = 0;
        try {
            if (args.length > 0) {
                long retoId = Long.parseLong(args[0].trim());
                System.setProperty("dba.challenge.id", String.valueOf(retoId));
            }
            ejecutar();
        } catch (Exception e) {
            System.err.println("Error en el rescate: " + e.getMessage());
            salida = 1;
        }
        System.exit(salida);
    }

    /** Arranca los cuatro agentes con createNewAgent (sin argumentos) y espera su finalización. */
    public static void ejecutar() throws Exception {
        ejecutarEnContenedor(
                contenedor -> {
                    // Santa va la última: su CFP tiene que encontrar ya a los demás.
                    arrancarNuevo(contenedor, Conversacion.ELFO, AgenteElfo.class);
                    arrancarNuevo(contenedor, Conversacion.RUDOLPH, AgenteRudolph.class);
                    AgentController buscador =
                            arrancarNuevo(contenedor, Conversacion.BUSCADOR, AgenteBuscador.class);
                    AgentController santa =
                            arrancarNuevo(contenedor, Conversacion.SANTA, AgenteSanta.class);
                    esperarFin(buscador);
                    esperarFin(santa);
                });
    }

    /** Arranca la misión con instancias preconstruidas (pensado para pruebas simuladas). */
    public static void ejecutar(AgenteSanta santa, AgenteBuscador buscador, AgenteRudolph rudolph)
            throws Exception {
        ejecutarEnContenedor(
                contenedor -> {
                    // Santa va la última: su CFP tiene que encontrar ya a los demás.
                    arrancar(contenedor, Conversacion.ELFO, new AgenteElfo());
                    arrancar(contenedor, Conversacion.RUDOLPH, rudolph);
                    AgentController finBuscador =
                            arrancar(contenedor, Conversacion.BUSCADOR, buscador);
                    AgentController finSanta = arrancar(contenedor, Conversacion.SANTA, santa);
                    esperarFin(finBuscador);
                    esperarFin(finSanta);
                });
    }

    private static void ejecutarEnContenedor(ArranqueContenedor arranque) throws Exception {
        Profile perfil = new ProfileImpl();
        perfil.setParameter(Profile.GUI, "false");
        perfil.setParameter(Profile.MAIN_PORT, System.getProperty("dba.jade.port", "1099"));
        AgentContainer contenedor = Runtime.instance().createMainContainer(perfil);
        if (contenedor == null)
            throw new IllegalStateException("No se pudo iniciar JADE; comprueba el puerto");
        try {
            arranque.iniciar(contenedor);
        } finally {
            contenedor.kill();
        }
    }

    private static AgentController arrancarNuevo(
            AgentContainer contenedor, String nombre, Class<? extends Agent> clase)
            throws StaleProxyException {
        AgentController agente = contenedor.createNewAgent(nombre, clase.getCanonicalName(), null);
        agente.start();
        return agente;
    }

    private static AgentController arrancar(AgentContainer contenedor, String nombre, Agent nuevo)
            throws StaleProxyException {
        AgentController agente = contenedor.acceptNewAgent(nombre, nuevo);
        agente.start();
        return agente;
    }

    private interface ArranqueContenedor {
        void iniciar(AgentContainer contenedor) throws Exception;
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
