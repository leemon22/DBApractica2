package rescate;

import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/** Cortes de red simulados: cada acción debe aplicarse exactamente una vez. */
public final class RecuperacionPrueba {
    private static final String CONTROL = "\"control\":{\"runId\":7,\"runStatus\":\"ACTIVE\"}";

    private static int aplicadas;
    private static int peticiones;
    private static int lecturas;

    public static void main(String[] args) throws Exception {
        HttpServer servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var hilos = Executors.newCachedThreadPool();
        servidor.setExecutor(hilos);
        servidor.createContext(
                "/",
                e -> {
                    String ruta = e.getRequestURI().getPath();
                    e.getRequestBody().readAllBytes();
                    int estado = 200;
                    boolean cortar = false;
                    String json;
                    if (ruta.endsWith("/actions/last")) {
                        estado = aplicadas == 0 ? 404 : 200;
                        json = accion();
                    } else if (ruta.endsWith("/actions")) {
                        peticiones++;
                        // 1: normal. 2: aplicada, respuesta perdida. 3: aplicada, 503.
                        // 4: perdida antes de aplicarse. 5: repetición de la 4.
                        if (peticiones != 4) aplicadas++;
                        cortar = peticiones == 2 || peticiones == 4;
                        if (peticiones == 3) estado = 503;
                        json = accion();
                    } else {
                        cortar = ++lecturas == 1;
                        json = "{\"value\":{\"x\":1}," + CONTROL + "}";
                    }
                    if (!cortar) {
                        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                        e.sendResponseHeaders(estado, bytes.length);
                        e.getResponseBody().write(bytes);
                    }
                    e.close();
                });
        servidor.start();
        try {
            var cliente =
                    new ClienteRescate(
                            "http://127.0.0.1:" + servidor.getAddress().getPort(), "ficticio");
            for (int esperadas = 1; esperadas <= 4; esperadas++) {
                exigir(cliente.actuar("7", 3, "grid.move.east", null).isAplicada(), "Sin aplicar");
                exigir(aplicadas == esperadas, "Acción " + esperadas + ": " + aplicadas);
            }
            exigir(peticiones == 5, "Solo debía repetirse la acción no registrada");
            exigir(cliente.leer("7", 3, "grid.position").getInt("x") == 1, "Lectura");
            exigir(lecturas == 2, "La lectura cortada se repite");
        } finally {
            servidor.stop(0);
            hilos.shutdownNow();
        }
        System.out.println("RECUPERACION_OK");
    }

    private static String accion() {
        return "{\"actionId\":" + aplicadas + ",\"actionStatus\":\"APPLIED\"," + CONTROL + "}";
    }

    private static void exigir(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }
}
