package rescate;

import base.ClienteHttpDba;
import base.Configuracion;
import base.ErrorHttp;
import base.LecturaSensor;
import base.RespuestaAccion;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cliente HTTP específico para los retos de rescate (Práctica 3). Amplía ClienteHttpDba con
 * descubrimiento de roles por reto, rutas por participante (/runs/{run}/agents/{tipo}/...) y
 * recuperación ante cortes o respuestas inciertas (503 RESULT_UNCONFIRMED / STARTED).
 */
public class ClienteRescate extends ClienteHttpDba {

    // Pausa entre reintentos de lectura o sondeos de una acción sin confirmar
    private static final long PAUSA_MS = 2_000;
    // Margen máximo de espera antes de rendirse (el run caduca a los 5 minutos sin acciones)
    private static final long LIMITE_MS = 240_000;
    // Número de consultas /actions/last sin registro antes de asumir que el POST no llegó
    private static final int CONSULTAS_ANTES_DE_REPETIR = 3;

    /** Capacidades y tipo de participante anunciados para un rol en GET /challenges/{id}. */
    public record Participante(
            int agentTypeId, Set<String> sensorCodes, Set<String> actionCodes) {}

    private final long pausaMs;

    /** Último actionId confirmado por ruta de acciones, para no confundirlo en /actions/last. */
    private final Map<String, Long> confirmadas = new ConcurrentHashMap<>();

    /** Constructor por defecto: carga URL y token desde config.properties con pausa estándar. */
    public ClienteRescate(Configuracion config) {
        super(config);
        this.pausaMs = PAUSA_MS;
    }

    /** Construye el cliente con URL y token explícitos y la pausa estándar de recuperación. */
    public ClienteRescate(String baseUrl, String token) {
        this(baseUrl, token, PAUSA_MS);
    }

    /** Constructor de paquete para pruebas locales con pausa configurable (0 ms). */
    ClienteRescate(String baseUrl, String token, long pausaMs) {
        super(baseUrl, token);
        this.pausaMs = Math.max(0, pausaMs);
    }

    /**
     * Consulta GET /challenges/{id}, valida que el reto sea GRID_2D de tipo RESCUE y devuelve
     * los participantes indexados por roleCode (SANTA, PRINCIPAL, RUDOLPH).
     */
    public Map<String, Participante> getParticipantes(long retoId)
            throws IOException, InterruptedException {
        JsonObject detalle = enviarGet("/challenges/" + retoId);

        // Validar tipo de entorno y misión antes de interpretar los roles
        String environmentType = leerTexto(detalle, "environmentType");
        if (!"GRID_2D".equals(environmentType)) {
            throw new IllegalStateException(
                    "El reto " + retoId + " no es GRID_2D: " + environmentType);
        }
        String missionType = leerTexto(detalle, "missionType");
        if (!"RESCUE".equals(missionType)) {
            throw new IllegalStateException(
                    "El reto " + retoId + " no es de rescate: " + missionType);
        }

        // Extraer el identificador y las capacidades de cada rol participante
        Map<String, Participante> participantes = new HashMap<>();
        if (detalle.has("agents") && detalle.get("agents").isJsonArray()) {
            for (JsonElement agente : detalle.getAsJsonArray("agents")) {
                JsonObject datos = agente.getAsJsonObject();
                String roleCode = datos.get("roleCode").getAsString();
                int agentTypeId = datos.get("agentTypeId").getAsInt();
                participantes.put(
                        roleCode,
                        new Participante(
                                agentTypeId,
                                leerConjunto(datos, "sensorCodes"),
                                leerConjunto(datos, "actionCodes")));
            }
        }
        return Map.copyOf(participantes);
    }

    /** Versión simplificada de getParticipantes que devuelve solo el agentTypeId de cada rol. */
    public Map<String, Integer> getRoles(long retoId) throws IOException, InterruptedException {
        Map<String, Integer> roles = new HashMap<>();
        for (var entrada : getParticipantes(retoId).entrySet()) {
            roles.put(entrada.getKey(), entrada.getValue().agentTypeId());
        }
        return roles;
    }

    /** Convierte un array JSON de códigos de sensores o acciones en un conjunto inmutable. */
    private static Set<String> leerConjunto(JsonObject objeto, String campo) {
        if (!objeto.has(campo) || !objeto.get(campo).isJsonArray()) return Set.of();
        Set<String> codigos = new HashSet<>();
        for (JsonElement elem : objeto.getAsJsonArray(campo)) {
            codigos.add(elem.getAsString());
        }
        return Set.copyOf(codigos);
    }

    /**
     * Envía una acción como un participante concreto y garantiza que no se duplica si se pierde la
     * respuesta o queda en estado STARTED. El campo request solo lo usan las acciones de Rudolph.
     */
    public RespuestaAccion actuar(String runId, int tipo, String accion, JsonObject request)
            throws IOException, InterruptedException {
        JsonObject cuerpo = new JsonObject();
        cuerpo.addProperty("actionCode", accion);
        if (request != null) cuerpo.add("request", request);
        String rutaBase = ruta(runId, tipo);
        String rutaAcciones = rutaBase + "/actions";
        long limite = System.currentTimeMillis() + LIMITE_MS;

        // Enviar la acción; ante fallo pasajero de red o 503/RUN_BUSY, consultar /actions/last
        JsonObject r;
        try {
            r = enviarPost(rutaAcciones, cuerpo.toString());
        } catch (IOException | ErrorHttp e) {
            if (!esPasajero(e)) throw e;
            r = recuperar(rutaAcciones, cuerpo, limite);
        }

        // Si el servidor registró la acción pero sigue en curso, sondear por su actionId
        if (enCurso(r)) {
            r = esperarResultado(rutaAcciones, r.get("actionId").getAsLong(), limite);
        }
        confirmadas.put(rutaAcciones, r.get("actionId").getAsLong());
        return new RespuestaAccion(
                leerTexto(r, "actionStatus"),
                leerTexto(r, "reasonCode"),
                parsearControl(r.getAsJsonObject("control")));
    }

    /** Consulta un sensor del participante indicado, reintentando ante cortes pasajeros de red. */
    public LecturaSensor leer(String runId, int tipo, String sensor)
            throws IOException, InterruptedException {
        JsonObject r = leerConReintentos(ruta(runId, tipo) + "/perceptions/" + sensor);
        return new LecturaSensor(
                sensor,
                parsearMapa(r.getAsJsonObject("value")),
                parsearControl(r.getAsJsonObject("control")));
    }

    /** Repite un POST de lectura de sensor mientras los errores sean temporales. */
    private JsonObject leerConReintentos(String ruta) throws IOException, InterruptedException {
        long limite = System.currentTimeMillis() + LIMITE_MS;
        while (true) {
            try {
                return enviarPost(ruta, "");
            } catch (IOException | ErrorHttp e) {
                if (!esPasajero(e) || System.currentTimeMillis() > limite) throw e;
                System.err.println("Corte en una lectura, se repite: " + e.getMessage());
                if (pausaMs > 0) Thread.sleep(pausaMs);
            }
        }
    }

    /**
     * Averigua el resultado de una acción cuya respuesta se perdió o devolvió error transitorio.
     * Consulta /actions/last antes de repetir el POST para no duplicar sorteos ni movimientos.
     */
    private JsonObject recuperar(String rutaAcciones, JsonObject cuerpo, long limite)
            throws IOException, InterruptedException {
        String cuerpoJson = cuerpo.toString();
        System.err.println("Acción sin respuesta, se consulta su resultado: " + cuerpoJson);
        int sinRegistro = 0;
        while (System.currentTimeMillis() < limite) {
            if (pausaMs > 0) Thread.sleep(pausaMs);
            try {
                JsonObject ultima = consultarUltima(rutaAcciones, cuerpo);
                if (ultima != null) {
                    if (!enCurso(ultima)) return ultima;
                    return esperarResultado(
                            rutaAcciones, ultima.get("actionId").getAsLong(), limite);
                } else if (++sinRegistro >= CONSULTAS_ANTES_DE_REPETIR) {
                    // Solo tras varias consultas sin rastro se reenvía la petición
                    sinRegistro = 0;
                    JsonObject r = enviarPost(rutaAcciones, cuerpoJson);
                    if (!enCurso(r)) return r;
                    return esperarResultado(rutaAcciones, r.get("actionId").getAsLong(), limite);
                }
            } catch (IOException | ErrorHttp e) {
                if (!esPasajero(e)) throw e;
            }
        }
        throw new IOException("DBA Lab no responde");
    }

    /** Consulta GET /actions/{actionId} periódicamente hasta que la acción deje de estar STARTED. */
    private JsonObject esperarResultado(String rutaAcciones, long actionId, long limite)
            throws IOException, InterruptedException {
        String rutaId = rutaAcciones + "/" + actionId;
        while (System.currentTimeMillis() < limite) {
            if (pausaMs > 0) Thread.sleep(pausaMs);
            try {
                JsonObject registro = enviarGet(rutaId);
                if (!enCurso(registro)) return registro;
            } catch (IOException | ErrorHttp e) {
                if (!esPasajero(e)) throw e;
            }
        }
        throw new IOException("DBA Lab no confirma el resultado de la acción " + actionId);
    }

    /**
     * Devuelve la última acción registrada en /actions/last si es posterior a la última confirmada
     * del rol y coincide su bloque input con la petición pendiente; si no, devuelve null.
     */
    private JsonObject consultarUltima(String rutaAcciones, JsonObject cuerpo)
            throws IOException, InterruptedException {
        try {
            JsonObject ultima = enviarGet(rutaAcciones + "/last");
            long id = ultima.get("actionId").getAsLong();
            if (id <= confirmadas.getOrDefault(rutaAcciones, 0L)) return null;
            if (ultima.has("input") && ultima.get("input").isJsonObject()) {
                if (!coincideInput(ultima.getAsJsonObject("input"), cuerpo)) return null;
            }
            return ultima;
        } catch (ErrorHttp e) {
            if (e.estado() == 404) return null;
            throw e;
        }
    }

    /** Comprueba que actionCode y, si procede, request coincidan con la acción pendiente. */
    private boolean coincideInput(JsonObject input, JsonObject esperado) {
        String accionInput = leerTexto(input, "actionCode");
        String accionEsperada = leerTexto(esperado, "actionCode");
        if (!Objects.equals(accionInput, accionEsperada)) return false;
        if (!esperado.has("request")) return true;
        JsonElement reqInput = input.get("request");
        JsonElement reqEsperado = esperado.get("request");
        if (reqInput == null || !reqInput.isJsonObject() || !reqEsperado.isJsonObject()) {
            return Objects.equals(reqInput, reqEsperado);
        }
        return objetosEquivalentesSinNulos(
                reqInput.getAsJsonObject(), reqEsperado.getAsJsonObject());
    }

    /** Compara dos objetos JSON ignorando propiedades opcionales con valor null. */
    private static boolean objetosEquivalentesSinNulos(JsonObject a, JsonObject b) {
        for (var entry : a.entrySet()) {
            JsonElement valA = entry.getValue();
            if (valA == null || valA.isJsonNull()) continue;
            JsonElement valB = b.get(entry.getKey());
            if (!Objects.equals(valA, valB)) return false;
        }
        for (var entry : b.entrySet()) {
            JsonElement valB = entry.getValue();
            if (valB == null || valB.isJsonNull()) continue;
            JsonElement valA = a.get(entry.getKey());
            if (!Objects.equals(valA, valB)) return false;
        }
        return true;
    }

    /** Indica si una acción sigue ejecutándose en el servidor. */
    private boolean enCurso(JsonObject accion) {
        return "STARTED".equals(leerTexto(accion, "actionStatus"));
    }

    /** Fallo de red, resultado sin confirmar (5xx) u operación en curso (RUN_BUSY): recuperable. */
    private static boolean esPasajero(Exception e) {
        if (!(e instanceof ErrorHttp http)) return true;
        String mensaje = e.getMessage();
        return http.estado() >= 500 || (mensaje != null && mensaje.contains("RUN_BUSY"));
    }

    /** Construye el prefijo de rutas REST para un participante concreto dentro de un run. */
    private static String ruta(String runId, int tipo) {
        return "/runs/" + runId + "/agents/" + tipo;
    }
}
