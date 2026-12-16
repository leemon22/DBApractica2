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

/**
 * Punto de entrada de la misión de rescate (Práctica 3). Arranca el contenedor principal de JADE
 * y lanza los cuatro agentes sin pasar argumentos ni instancias externas. Uso: LanzadorRescate
 * [20|21|22].
 */
public class LanzadorRescate {

    private LanzadorRescate() {}

    /**
     * Fija opcionalmente dba.challenge.id desde la línea de órdenes y lanza la misión. Termina con
     * código 0 solo si DBA Lab confirma la entrega; en cualquier otro caso, con 1.
     */
    public static void main(String[] args) {
        int salida = 1;
        try {
            if (args.length > 0) {
                long retoId = Long.parseLong(args[0].trim());
                System.setProperty("dba.challenge.id", String.valueOf(retoId));
            }
            if (ejecutar()) salida = 0;
            else System.err.println("La misión no se ha completado.");
        } catch (Exception e) {
            System.err.println("Error en el rescate: " + e.getMessage());
        }
        System.exit(salida);
    }

    /**
     * Arranca los cuatro agentes con createNewAgent (sin argumentos) y espera su finalización.
     *
     * @return true si la misión se ha completado
     */
    public static boolean ejecutar() throws Exception {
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
        return AgenteSanta.isMisionCumplida();
    }

    /**
     * Arranca la misión con instancias preconstruidas (pensado para pruebas simuladas).
     *
     * @return true si la misión se ha completado
     */
    public static boolean ejecutar(
            AgenteSanta santa, AgenteBuscador buscador, AgenteRudolph rudolph) throws Exception {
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
        return AgenteSanta.isMisionCumplida();
    }

    /** Crea el contenedor JADE, ejecuta la secuencia de arranque y lo cierra al terminar. */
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

    /** Crea e inicia un agente por clase sin argumentos, siguiendo el estándar de JADE. */
    private static AgentController arrancarNuevo(
            AgentContainer contenedor, String nombre, Class<? extends Agent> clase)
            throws StaleProxyException {
        AgentController agente = contenedor.createNewAgent(nombre, clase.getCanonicalName(), null);
        agente.start();
        return agente;
    }

    /** Registra e inicia una instancia ya construida (uso exclusivo de pruebas locales). */
    private static AgentController arrancar(AgentContainer contenedor, String nombre, Agent nuevo)
            throws StaleProxyException {
        AgentController agente = contenedor.acceptNewAgent(nombre, nuevo);
        agente.start();
        return agente;
    }

    /** Secuencia que crea los agentes en el contenedor y espera a que terminen. */
    private interface ArranqueContenedor {
        void iniciar(AgentContainer contenedor) throws Exception;
    }

    /** Espera a que el agente termine: getState() lanza StaleProxyException cuando el agente ya no existe. */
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
