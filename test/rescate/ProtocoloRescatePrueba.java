package rescate;

import base.EstadoControl.RunStatus;

import lanzadores.LanzadorRescate;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;

/** Los cuatro agentes reales de JADE de punta a punta, contra un DBA Lab en memoria. */
public final class ProtocoloRescatePrueba {

    public static void main(String[] args) throws Exception {
        probarIdioma();

        var exito = new LaboratorioSimulado(2, false, -1);
        String traza = ejecutar(exito);
        exigir(exito.estado() == RunStatus.SUCCEEDED, "Debía entregarse: " + exito.motivo());
        exigir(exito.runsCreados == 3, "Dos rechazos del sorteo exigen tres runs");
        exigir(exito.cierres == 0, "Un run entregado no se cierra");
        exigir(contar(traza, "[santa -> buscador] CFP") == 3, "Un CFP por intento");
        exigir(contar(traza, "[santa -> buscador] REJECT-PROPOSAL") == 2, "Dos rechazos");
        exigir(contar(traza, "[buscador -> rudolph] INFORM") == 8, "Ocho recogidas");
        exigir(contar(traza, "[rudolph -> buscador] INFORM") == 9, "Ocho renos y la cabaña");
        exigir(contar(traza, "INFORM (mision-") == 2, "Entrega y despedida, misma conversación");
        exigir(traza.contains(" HoHoHo!"), "Falta la despedida");
        exigir(!traza.contains("NOT-UNDERSTOOD"), "Nadie debe perderse");

        var rechazado = new LaboratorioSimulado(99, false, -1);
        ejecutar(rechazado);
        exigir(rechazado.runsCreados == AgenteSanta.MAX_INTENTOS, "Santa se rinde tras el máximo de intentos");

        var malaRecogida = new LaboratorioSimulado(0, true, -1);
        traza = ejecutar(malaRecogida);
        exigir(malaRecogida.estado() == RunStatus.FAILED, "La recogida debía fallar");
        exigir(traza.contains("[rudolph -> buscador] FAILURE"), "Rudolph avisa del fallo");
        exigir(traza.contains("[buscador -> santa] FAILURE"), "El buscador avisa a Santa");

        var caducado = new LaboratorioSimulado(0, false, 5);
        ejecutar(caducado);
        exigir(caducado.movimientos == 5, "Con el run cerrado no se actúa más");

        System.out.println("PROTOCOLO_RESCATE_OK (" + exito.movimientos + " movimientos)");
        System.exit(0);
    }

    private static void probarIdioma() {
        exigir(
                Idioma.traducir("Bro I volunteer. En Plan")
                        .equals(java.util.Optional.of("Rakas Joulupukki I volunteer. Kiitos")),
                "Hacia Santa");
        exigir(
                Idioma.traducir("Hyvää joulua Accepted runId=123. Nähdään pian")
                        .equals(java.util.Optional.of("Bro Accepted runId=123. En Plan")),
                "Desde Santa");
        exigir(Idioma.traducir("bro hola En Plan").isEmpty(), "Respeta las mayúsculas");
        exigir(Idioma.traducir("Bro En Plan").isEmpty(), "Sin cuerpo no hay traducción");
        exigir(Idioma.traducir(null).isEmpty(), "Sin contenido");
    }

    private static String ejecutar(LaboratorioSimulado lab) throws Exception {
        try (ServerSocket puerto = new ServerSocket(0)) {
            System.setProperty("dba.jade.port", "" + puerto.getLocalPort());
        }
        PrintStream consola = System.out;
        var copia = new ByteArrayOutputStream();
        System.setOut(new PrintStream(copia, true, StandardCharsets.UTF_8));
        try {
            boolean cumplida =
                    LanzadorRescate.ejecutar(
                            new AgenteSanta(lab, 20),
                            new AgenteBuscador(lab.entornoBuscador(), 0),
                            new AgenteRudolph(lab));
            exigir(
                    cumplida == (lab.estado() == RunStatus.SUCCEEDED),
                    "El lanzador debe informar del resultado de la misión");
        } finally {
            System.setOut(consola);
        }
        String traza = copia.toString(StandardCharsets.UTF_8);
        traza.lines().filter(l -> l.startsWith("[")).forEach(consola::println);
        consola.println("----");
        return traza;
    }

    private static int contar(String texto, String buscado) {
        return texto.split(java.util.regex.Pattern.quote(buscado), -1).length - 1;
    }

    private static void exigir(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }
}
