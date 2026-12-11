package lanzadores;

import base.BucleAgentico;
import base.Configuracion;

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
import rescate.ClienteRescate;
import rescate.Conversacion;
import rescate.LaboratorioDba;

/** Arranca los cuatro agentes del rescate. Uso: LanzadorRescate [20|21|22]. */
public class LanzadorRescate {

    private LanzadorRescate() {}

    /** El mapa se indica como argumento o en DBA_CHALLENGE_ID. */
    public static void main(String[] args) {
        int salida = 0;
        try {
            Configuracion config = new Configuracion();
            long retoId =
                    args.length > 0
                            ? Long.parseLong(args[0])
                            : config.getChallengeId()
                                    .orElseThrow(() -> new IllegalStateException("Falta el mapa"));
            LaboratorioDba lab = new LaboratorioDba(new ClienteRescate(config), retoId);
            ejecutar(
                    new AgenteSanta(lab, retoId),
                    new AgenteBuscador(
                            lab.entornoBuscador(), BucleAgentico.DELAY_PREDETERMINADO_MS),
                    new AgenteRudolph(lab));
        } catch (Exception e) {
            System.err.println("Error en el rescate: " + e.getMessage());
            salida = 1;
        }
        System.exit(salida);
    }

    /** Arranca la misión y bloquea hasta que terminan Santa y el buscador. */
    public static void ejecutar(AgenteSanta santa, AgenteBuscador buscador, AgenteRudolph rudolph)
            throws Exception {
        Profile perfil = new ProfileImpl();
        perfil.setParameter(Profile.GUI, "false");
        perfil.setParameter(Profile.MAIN_PORT, System.getProperty("dba.jade.port", "1099"));
        AgentContainer contenedor = Runtime.instance().createMainContainer(perfil);
        if (contenedor == null)
            throw new IllegalStateException("No se pudo iniciar JADE; comprueba el puerto");
        try {
            // Santa va la última: su CFP tiene que encontrar ya a los demás.
            arrancar(contenedor, Conversacion.ELFO, new AgenteElfo());
            arrancar(contenedor, Conversacion.RUDOLPH, rudolph);
            AgentController finBuscador = arrancar(contenedor, Conversacion.BUSCADOR, buscador);
            AgentController finSanta = arrancar(contenedor, Conversacion.SANTA, santa);
            esperarFin(finBuscador);
            esperarFin(finSanta);
        } finally {
            contenedor.kill();
        }
    }

    /** Los agentes llegan ya construidos: no hacen falta argumentos de JADE. */
    private static AgentController arrancar(AgentContainer contenedor, String nombre, Agent nuevo)
            throws StaleProxyException {
        AgentController agente = contenedor.acceptNewAgent(nombre, nuevo);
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
