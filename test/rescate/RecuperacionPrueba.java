package rescate;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/**
 * Pruebas de recuperación ante cortes de red y respuestas inciertas en ClienteRescate. Verifica
 * mediante un servidor HTTP local que las acciones no se duplican al perderse la respuesta, al
 * devolver 503 o STARTED, ni al haber diferencias de campos null en input.request.
 */
public final class RecuperacionPrueba {
    private static final String CONTROL = "\"control\":{\"runId\":7,\"runStatus\":\"ACTIVE\"}";

    // Contadores y estado simulado compartidos con el hilo del servidor HTTP
    private static volatile int aplicadas;
    private static volatile int peticiones;
    private static volatile int lecturas;
    private static volatile int consultasId;
    private static volatile String ultimoStatus = "APPLIED";
    private static volatile String ultimoInputJson = "{\"actionCode\":\"grid.move.east\"}";

    /** Lanza el servidor HTTP simulado y verifica todos los escenarios de recuperación. */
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
                        json = accion(ultimoStatus, ultimoInputJson);
                    } else if (ruta.matches(".*/actions/\\d+")) {
                        consultasId++;
                        json = accion(consultasId < 2 ? "STARTED" : "APPLIED", ultimoInputJson);
                    } else if (ruta.endsWith("/actions")) {
                        peticiones++;
                        // 1: normal. 2: aplicada, respuesta perdida. 3: aplicada, 503.
                        // 4: perdida antes de aplicarse. 5: repetición de la 4.
                        // 6: STARTED y se resuelve consultando GET /actions/{id}.
                        // 7: perdida con request FIRST, /last devuelve objectiveId:null.
                        // 8: perdida pero /last devuelve STARTED y luego APPLIED por /actions/{id}.
                        // 9: perdida con /last de otro actionCode -> debe repetir tras 3 consultas.
                        if (peticiones != 4) aplicadas++;
                        cortar =
                                peticiones == 2
                                        || peticiones == 4
                                        || peticiones == 7
                                        || peticiones == 8
                                        || peticiones == 9;
                        if (peticiones == 3) estado = 503;
                        if (peticiones == 7) {
                            ultimoStatus = "APPLIED";
                            ultimoInputJson =
                                    "{\"actionCode\":\"grid.rescue.next-objective\","
                                            + "\"request\":{\"kind\":\"FIRST\",\"objectiveId\":null}}";
                        } else if (peticiones == 8) {
                            ultimoStatus = "STARTED";
                            ultimoInputJson = "{\"actionCode\":\"grid.move.east\"}";
                        } else if (peticiones == 9) {
                            ultimoStatus = "APPLIED";
                            ultimoInputJson = "{\"actionCode\":\"grid.move.west\"}";
                        } else if (peticiones == 10) {
                            ultimoInputJson = "{\"actionCode\":\"grid.move.east\"}";
                        }
                        json = accion(peticiones == 6 ? "STARTED" : "APPLIED", ultimoInputJson);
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
                            "http://127.0.0.1:" + servidor.getAddress().getPort(), "ficticio", 0);
            for (int esperadas = 1; esperadas <= 5; esperadas++) {
                exigir(cliente.actuar("7", 3, "grid.move.east", null).isAplicada(), "Sin aplicar");
                exigir(aplicadas == esperadas, "Acción " + esperadas + ": " + aplicadas);
            }
            exigir(peticiones == 6, "Solo debía repetirse la acción no registrada");
            exigir(consultasId == 2, "Debe consultar GET /actions/{id} hasta terminar");

            // 7: request FIRST con objectiveId:null en /actions/last -> no repite POST.
            JsonObject reqFirst = new JsonObject();
            reqFirst.addProperty("kind", "FIRST");
            exigir(
                    cliente.actuar("7", 2, "grid.rescue.next-objective", reqFirst).isAplicada(),
                    "FIRST con campo null en input");
            exigir(peticiones == 7 && aplicadas == 6, "No debía repetir FIRST");

            // 8: /actions/last devuelve STARTED -> pasa a esperarResultado con GET /actions/{id}.
            consultasId = 0;
            exigir(cliente.actuar("7", 3, "grid.move.east", null).isAplicada(), "STARTED en /last");
            exigir(peticiones == 8 && aplicadas == 7, "No debía repetir en STARTED en /last");
            exigir(consultasId == 2, "Debía sondear GET /actions/{id} tras /last STARTED");

            // 9: /actions/last devuelve otro actionCode -> no coincide y repite POST.
            exigir(cliente.actuar("7", 3, "grid.move.east", null).isAplicada(), "Mismatch input");
            exigir(peticiones == 10 && aplicadas == 9, "Debía repetir POST si input no coincide");

            exigir(cliente.leer("7", 3, "grid.position").getInt("x") == 1, "Lectura");
            exigir(lecturas == 2, "La lectura cortada se repite");
        } finally {
            servidor.stop(0);
            hilos.shutdownNow();
        }
        System.out.println("RECUPERACION_OK");
    }

    /** Construye el JSON de respuesta simulada para /actions, /actions/last y /actions/{id}. */
    private static String accion(String status, String inputJson) {
        return "{\"actionId\":"
                + aplicadas
                + ",\"actionStatus\":\""
                + status
                + "\",\"input\":"
                + inputJson
                + ","
                + CONTROL
                + "}";
    }

    private static void exigir(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }
}
