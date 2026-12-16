package rescate;

import com.sun.net.httpserver.HttpServer;

import grid.Direccion;
import grid.Posicion;
import grid.SensoresGrid;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;

/**
 * Pruebas unitarias de EntornoBuscadorDba y LaboratorioDba frente a un servidor HTTP local.
 * Verifica la caché de posición/energía, la confirmación oficial al llegar, el desfase, el
 * sensor de energía opcional y la validación de roles y objetivos.
 */
public final class EntornoBuscadorDbaPrueba {

    private static final String CONTROL_ACTIVO = "\"control\":{\"runId\":7,\"runStatus\":\"ACTIVE\"}";

    /** Ejecuta la batería de pruebas de EntornoBuscadorDba y LaboratorioDba. */
    public static void main(String[] args) throws Exception {
        probarNavegacionConCache();
        probarSinSensorDeEnergia();
        probarCierreEnLectura();
        probarMovimientoRechazado();
        probarDesfaseAlLlegar();
        probarDosTramosSeguidos();
        probarCeldaYaVisitada();
        probarLaboratorioDba();
        System.out.println("ENTORNO_BUSCADOR_DBA_OK");
    }

    /** Comprueba la caché de posición/energía y la confirmación oficial al llegar al destino. */
    private static void probarNavegacionConCache() throws Exception {
        var estado = new EstadoSimulado(0, 0, 10);
        try (var srv = ServidorPrueba.iniciar(estado)) {
            var cliente = new ClienteRescate(srv.url(), "ficticio", 0);
            var entorno = new EntornoBuscadorDba(cliente, 3, true);
            entorno.unirse("7");
            entorno.fijarObjetivo(new Posicion(2, 0));

            // Paso 1 (sincronización inicial): lee position, bumpers y energy.
            SensoresGrid s1 = entorno.leerSensores();
            exigir(s1.posicion().equals(new Posicion(0, 0)), "Posición inicial");
            exigir(s1.energiaRestante() == 10, "Energía inicial");
            exigir(estado.posCalls == 1 && estado.bumperCalls == 1 && estado.energyCalls == 1,
                    "Lecturas iniciales inesperadas");

            entorno.ejecutarAccion(Direccion.ESTE);

            // Paso 2 (intermedio): solo debe leer bumpers; posición y energía se actualizan en local.
            SensoresGrid s2 = entorno.leerSensores();
            exigir(s2.posicion().equals(new Posicion(1, 0)), "Posición cacheada (1,0)");
            exigir(s2.energiaRestante() == 9, "Energía decrementada");
            exigir(estado.posCalls == 1 && estado.bumperCalls == 2 && estado.energyCalls == 1,
                    "Paso intermedio debía leer solo bumpers");

            entorno.ejecutarAccion(Direccion.ESTE);

            // Llegada estimada (2,0): debe confirmar grid.position oficial sin leer bumpers.
            SensoresGrid s3 = entorno.leerSensores();
            exigir(s3.enObjetivo(), "Debe estar en objetivo");
            exigir(s3.energiaRestante() == 8, "Energía tras llegar");
            exigir(estado.posCalls == 2, "Debe confirmar posición oficial al llegar");
            exigir(estado.bumperCalls == 2, "No debe leer bumpers al confirmar llegada");
            exigir(estado.energyCalls == 1, "No debe releer energy");
            exigir(estado.actionCalls == 2, "Dos acciones ejecutadas");
        }
    }

    /** Comprueba que sin sensor de energía no se consulta grid.energy y el modo es UNLIMITED. */
    private static void probarSinSensorDeEnergia() throws Exception {
        var estado = new EstadoSimulado(0, 0, 10);
        try (var srv = ServidorPrueba.iniciar(estado)) {
            var cliente = new ClienteRescate(srv.url(), "ficticio", 0);
            var entorno = new EntornoBuscadorDba(cliente, 3, false);
            entorno.unirse("7");
            entorno.fijarObjetivo(new Posicion(1, 0));

            SensoresGrid s = entorno.leerSensores();
            exigir("UNLIMITED".equals(s.modoEnergia()), "Modo sin sensor de energía");
            exigir(s.energiaRestante() == Integer.MAX_VALUE, "Energía ilimitada");
            exigir(estado.energyCalls == 0, "No debe consultar grid.energy");
        }
    }

    /** Comprueba que si el run termina durante una lectura se detiene inmediatamente. */
    private static void probarCierreEnLectura() throws Exception {
        var estado = new EstadoSimulado(0, 0, 10);
        estado.terminarEnBumpers = true;
        try (var srv = ServidorPrueba.iniciar(estado)) {
            var cliente = new ClienteRescate(srv.url(), "ficticio", 0);
            var entorno = new EntornoBuscadorDba(cliente, 3, false);
            entorno.unirse("7");
            entorno.fijarObjetivo(new Posicion(1, 0));

            boolean fallo = false;
            try {
                entorno.leerSensores();
            } catch (IllegalStateException esperado) {
                fallo = true;
            }
            exigir(fallo, "Debe lanzar excepción si el run termina durante la lectura");
            exigir(!entorno.isActivo(), "El entorno debe quedar inactivo");
        }
    }

    /** Comprueba que un movimiento REJECTED invalida la caché y fuerza re-sincronización. */
    private static void probarMovimientoRechazado() throws Exception {
        var estado = new EstadoSimulado(0, 0, 10);
        try (var srv = ServidorPrueba.iniciar(estado)) {
            var cliente = new ClienteRescate(srv.url(), "ficticio", 0);
            var entorno = new EntornoBuscadorDba(cliente, 3, false);
            entorno.unirse("7");
            entorno.fijarObjetivo(new Posicion(2, 0));

            entorno.leerSensores();
            estado.rechazarProximaAccion = true;
            boolean fallo = false;
            try {
                entorno.ejecutarAccion(Direccion.ESTE);
            } catch (IllegalStateException esperado) {
                fallo = true;
            }
            exigir(fallo, "Debe lanzar excepción en acción rechazada");

            // Al invalidar la caché tras rechazo, la siguiente lectura debe re-sincronizar position.
            entorno.leerSensores();
            exigir(estado.posCalls == 2, "Debe re-leer grid.position tras un rechazo");
        }
    }

    /** Comprueba que si la posición oficial difiere al llegar se re-sincronizan bumpers y energía. */
    private static void probarDesfaseAlLlegar() throws Exception {
        var estado = new EstadoSimulado(0, 0, 10);
        try (var srv = ServidorPrueba.iniciar(estado)) {
            var cliente = new ClienteRescate(srv.url(), "ficticio", 0);
            var entorno = new EntornoBuscadorDba(cliente, 3, true);
            entorno.unirse("7");
            entorno.fijarObjetivo(new Posicion(1, 0));

            entorno.leerSensores(); // pos=1, bumpers=1, energy=1
            entorno.ejecutarAccion(Direccion.ESTE);
            // Simulamos que el servidor tiene otra posición oficial distinta de (1,0).
            estado.x = 0;

            SensoresGrid s = entorno.leerSensores();
            exigir(!s.enObjetivo(), "No debe dar llegada si grid.position oficial difiere");
            exigir(s.posicion().equals(new Posicion(0, 0)), "Debe adoptar la posición oficial");
            exigir(estado.posCalls == 2, "Debe haber consultado grid.position oficial");
            exigir(estado.bumperCalls == 2, "Debe leer bumpers tras detectar desfase");
            exigir(estado.energyCalls == 2, "Debe leer energy tras detectar desfase");
        }
    }

    /** Comprueba que entre dos destinos consecutivos se reutiliza la posición ya confirmada. */
    private static void probarDosTramosSeguidos() throws Exception {
        var estado = new EstadoSimulado(0, 0, 10);
        try (var srv = ServidorPrueba.iniciar(estado)) {
            var cliente = new ClienteRescate(srv.url(), "ficticio", 0);
            var entorno = new EntornoBuscadorDba(cliente, 3, true);
            entorno.unirse("7");

            // Tramo 1: (0,0) -> (1,0)
            entorno.fijarObjetivo(new Posicion(1, 0));
            entorno.leerSensores();
            entorno.ejecutarAccion(Direccion.ESTE);
            exigir(entorno.leerSensores().enObjetivo(), "Llegada tramo 1");

            // Tramo 2: (1,0) -> (2,0) reutilizando la posición oficial ya confirmada.
            entorno.fijarObjetivo(new Posicion(2, 0));
            SensoresGrid inicioTramo2 = entorno.leerSensores();
            exigir(!inicioTramo2.enObjetivo(), "Inicio tramo 2");
            exigir(estado.posCalls == 2, "No debe releer position al empezar tramo 2");
            exigir(estado.energyCalls == 1, "No debe releer energy al empezar tramo 2");
            exigir(estado.bumperCalls == 2, "Solo debe leer bumpers en tramo 2");

            entorno.ejecutarAccion(Direccion.ESTE);
            exigir(entorno.leerSensores().enObjetivo(), "Llegada tramo 2");
            exigir(estado.posCalls == 3, "Debe confirmar posición oficial al final del tramo 2");
        }
    }

    /** Al volver a una celda ya visitada se reutilizan sus bumpers: el paso cuesta una petición. */
    private static void probarCeldaYaVisitada() throws Exception {
        var estado = new EstadoSimulado(0, 0, 10);
        try (var srv = ServidorPrueba.iniciar(estado)) {
            var cliente = new ClienteRescate(srv.url(), "ficticio", 0);
            var entorno = new EntornoBuscadorDba(cliente, 3, true);
            entorno.unirse("7");
            entorno.fijarObjetivo(new Posicion(5, 0));

            // Quien anota en el mapa es la política; aquí se hace a mano
            SensoresGrid primera = entorno.leerSensores(); // (0,0): sincronización, lee bumpers
            entorno.getMapa().registrar(primera.posicion(), primera.bloqueadas());
            entorno.ejecutarAccion(Direccion.ESTE);
            entorno.leerSensores(); // (1,0): celda nueva, lee bumpers
            exigir(estado.bumperCalls == 2, "Dos celdas nuevas, dos lecturas de bumpers");

            entorno.ejecutarAccion(Direccion.OESTE);
            SensoresGrid vuelta = entorno.leerSensores(); // (0,0) otra vez
            exigir(vuelta.posicion().equals(new Posicion(0, 0)), "De vuelta en (0,0)");
            exigir(estado.bumperCalls == 2, "En una celda ya visitada no se leen los bumpers");
            // El servidor simulado no marca ningún muro: se devuelve lo leído, sin añadir nada
            exigir(vuelta.bloqueadas().isEmpty(), "Bumpers de (0,0) tal como se leyeron");

            // Otro run: lo recordado no vale
            entorno.unirse("7");
            entorno.leerSensores();
            exigir(estado.bumperCalls == 3, "Tras unirse a otro run vuelve a leer");
        }
    }

    /** Comprueba las validaciones de LaboratorioDba sobre roles, tipo de reto y kind=NONE. */
    private static void probarLaboratorioDba() throws Exception {
        var estado = new EstadoSimulado(0, 0, 10);
        try (var srv = ServidorPrueba.iniciar(estado)) {
            var cliente = new ClienteRescate(srv.url(), "ficticio", 0);

            // Reto válido sin grid.energy en PRINCIPAL.
            estado.sensorCodesPrincipal = "[\"grid.position\",\"grid.bumpers\"]";
            var labSinEnergia = new LaboratorioDba(cliente, 20);
            var entornoSin = labSinEnergia.entornoBuscador();
            entornoSin.unirse("7");
            entornoSin.fijarObjetivo(new Posicion(1, 0));
            exigir(
                    "UNLIMITED".equals(entornoSin.leerSensores().modoEnergia()),
                    "Sin grid.energy en sensorCodes debe ser UNLIMITED");
            exigir(estado.energyCalls == 0, "No debe consultar grid.energy si no está en sensorCodes");

            // Reto con missionType != RESCUE debe rechazarse.
            estado.missionType = "OTHER";
            boolean falloTipo = false;
            try {
                new LaboratorioDba(cliente, 20);
            } catch (IllegalStateException esperado) {
                falloTipo = true;
            }
            exigir(falloTipo, "Debe rechazar missionType distinto de RESCUE");
            estado.missionType = "RESCUE";

            // Rol faltante debe rechazarse.
            estado.incluirRudolph = false;
            boolean falloRol = false;
            try {
                new LaboratorioDba(cliente, 20);
            } catch (IllegalStateException esperado) {
                falloRol = true;
            }
            exigir(falloRol, "Debe rechazar reto si falta RUDOLPH");
            estado.incluirRudolph = true;

            // grid.rescue.objective con kind="NONE" debe lanzar FalloMision.
            var lab = new LaboratorioDba(cliente, 20);
            estado.objectiveKind = "NONE";
            boolean falloNone = false;
            try {
                lab.primerObjetivo("7");
            } catch (FalloMision esperado) {
                falloNone = true;
            }
            exigir(falloNone, "kind=NONE debe lanzar FalloMision");
        }
    }

    /** Estado compartido entre el servidor HTTP de prueba y los casos de verificación. */
    private static final class EstadoSimulado {
        volatile int x;
        volatile int y;
        volatile int energia;
        volatile int posCalls;
        volatile int bumperCalls;
        volatile int energyCalls;
        volatile int actionCalls;
        volatile boolean terminarEnBumpers;
        volatile boolean rechazarProximaAccion;
        volatile String missionType = "RESCUE";
        volatile boolean incluirRudolph = true;
        volatile String sensorCodesPrincipal =
                "[\"grid.position\",\"grid.bumpers\",\"grid.energy\"]";
        volatile String objectiveKind = "REINDEER";

        EstadoSimulado(int x, int y, int energia) {
            this.x = x;
            this.y = y;
            this.energia = energia;
        }
    }

    /** Servidor HTTP mínimo en loopback que simula las rutas REST de DBA Lab. */
    private static final class ServidorPrueba implements AutoCloseable {
        private final HttpServer server;
        private final java.util.concurrent.ExecutorService hilos;

        private ServidorPrueba(HttpServer server, java.util.concurrent.ExecutorService hilos) {
            this.server = server;
            this.hilos = hilos;
        }

        static ServidorPrueba iniciar(EstadoSimulado st) throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            var hilos = Executors.newCachedThreadPool();
            server.setExecutor(hilos);
            server.createContext(
                    "/",
                    e -> {
                        String ruta = e.getRequestURI().getPath();
                        String cuerpo =
                                new String(
                                        e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                        String json;
                        if (ruta.equals("/challenges/20")) {
                            String rudolph =
                                    st.incluirRudolph
                                            ? ",{\"roleCode\":\"RUDOLPH\",\"agentTypeId\":2,\"sensorCodes\":[\"grid.rescue.objective\"],\"actionCodes\":[\"grid.rescue.next-objective\"]}"
                                            : "";
                            json =
                                    "{\"id\":20,\"environmentType\":\"GRID_2D\",\"missionType\":\""
                                            + st.missionType
                                            + "\",\"agents\":["
                                            + "{\"roleCode\":\"SANTA\",\"agentTypeId\":1,\"sensorCodes\":[],\"actionCodes\":[\"grid.rescue.validate\",\"grid.rescue.deliver\"]},"
                                            + "{\"roleCode\":\"PRINCIPAL\",\"agentTypeId\":3,\"sensorCodes\":"
                                            + st.sensorCodesPrincipal
                                            + ",\"actionCodes\":[]}"
                                            + rudolph
                                            + "]}";
                        } else if (ruta.equals("/runs/7")) {
                            json = "{\"runId\":7,\"runStatus\":\"ACTIVE\"}";
                        } else if (ruta.endsWith("/perceptions/grid.rescue.objective")) {
                            json =
                                    "{\"value\":{\"kind\":\""
                                            + st.objectiveKind
                                            + "\",\"id\":1,\"x\":1,\"y\":0},"
                                            + CONTROL_ACTIVO
                                            + "}";
                        } else if (ruta.endsWith("/perceptions/grid.position")) {
                            st.posCalls++;
                            json =
                                    "{\"value\":{\"x\":"
                                            + st.x
                                            + ",\"y\":"
                                            + st.y
                                            + "},"
                                            + CONTROL_ACTIVO
                                            + "}";
                        } else if (ruta.endsWith("/perceptions/grid.bumpers")) {
                            st.bumperCalls++;
                            String ctrl =
                                    st.terminarEnBumpers
                                            ? "\"control\":{\"runId\":7,\"runStatus\":\"EXPIRED\",\"reasonCode\":\"TIMEOUT\"}"
                                            : CONTROL_ACTIVO;
                            json =
                                    "{\"value\":{\"north\":false,\"east\":false,\"south\":false,\"west\":false},"
                                            + ctrl
                                            + "}";
                        } else if (ruta.endsWith("/perceptions/grid.energy")) {
                            st.energyCalls++;
                            json =
                                    "{\"value\":{\"mode\":\"FINITE\",\"remaining\":"
                                            + st.energia
                                            + "},"
                                            + CONTROL_ACTIVO
                                            + "}";
                        } else if (ruta.endsWith("/actions")) {
                            st.actionCalls++;
                            if (st.rechazarProximaAccion) {
                                st.rechazarProximaAccion = false;
                                json =
                                        "{\"actionId\":"
                                                + st.actionCalls
                                                + ",\"actionStatus\":\"REJECTED\",\"reasonCode\":\"BLOCKED\","
                                                + CONTROL_ACTIVO
                                                + "}";
                            } else {
                                if (cuerpo.contains("grid.move.east")) st.x++;
                                st.energia--;
                                json =
                                        "{\"actionId\":"
                                                + st.actionCalls
                                                + ",\"actionStatus\":\"APPLIED\","
                                                + CONTROL_ACTIVO
                                                + "}";
                            }
                        } else {
                            json = "{" + CONTROL_ACTIVO + "}";
                        }
                        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                        e.sendResponseHeaders(200, bytes.length);
                        e.getResponseBody().write(bytes);
                        e.close();
                    });
            server.start();
            return new ServidorPrueba(server, hilos);
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
            hilos.shutdownNow();
        }
    }

    private static void exigir(boolean condicion, String mensaje) {
        if (!condicion) throw new AssertionError(mensaje);
    }
}
