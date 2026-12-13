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
 * Añade al cliente de la P2 las rutas por participante (/runs/{run}/agents/{tipo}/...) y la
 * recuperación ante cortes: una lectura se repite; una acción, solo si consta que no se registró.
 */
public class ClienteRescate extends ClienteHttpDba {

    private static final long PAUSA_MS = 2_000;
    private static final long LIMITE_MS = 240_000; // El run caduca a los 5 minutos sin acciones.
    private static final int CONSULTAS_ANTES_DE_REPETIR = 3;

    /** Capacidades y tipo de participante de un rol en DBA Lab. */
    public record Participante(
            int agentTypeId, Set<String> sensorCodes, Set<String> actionCodes) {}

    private final long pausaMs;

    /** Última acción confirmada de cada participante: ruta de acciones -> actionId. */
    private final Map<String, Long> confirmadas = new ConcurrentHashMap<>();

    public ClienteRescate(Configuracion config) {
        super(config);
        this.pausaMs = PAUSA_MS;
    }

    public ClienteRescate(String baseUrl, String token) {
        this(baseUrl, token, PAUSA_MS);
    }

    ClienteRescate(String baseUrl, String token, long pausaMs) {
        super(baseUrl, token);
        this.pausaMs = Math.max(0, pausaMs);
    }

    /** GET /challenges/{id}: participantes del reto de rescate indexados por roleCode. */
    public Map<String, Participante> getParticipantes(long retoId)
            throws IOException, InterruptedException {
        JsonObject detalle = enviarGet("/challenges/" + retoId);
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

    /** GET /challenges/{id}: agentTypeId de cada rol (SANTA, PRINCIPAL y RUDOLPH). */
    public Map<String, Integer> getRoles(long retoId) throws IOException, InterruptedException {
        Map<String, Integer> roles = new HashMap<>();
        for (var entrada : getParticipantes(retoId).entrySet()) {
            roles.put(entrada.getKey(), entrada.getValue().agentTypeId());
        }
        return roles;
    }

    private static Set<String> leerConjunto(JsonObject objeto, String campo) {
        if (!objeto.has(campo) || !objeto.get(campo).isJsonArray()) return Set.of();
        Set<String> codigos = new HashSet<>();
        for (JsonElement elem : objeto.getAsJsonArray(campo)) {
            codigos.add(elem.getAsString());
        }
        return Set.copyOf(codigos);
    }

    /** El request es opcional: solo lo llevan las acciones de Rudolph. */
    public RespuestaAccion actuar(String runId, int tipo, String accion, JsonObject request)
            throws IOException, InterruptedException {
        JsonObject cuerpo = new JsonObject();
        cuerpo.addProperty("actionCode", accion);
        if (request != null) cuerpo.add("request", request);
        String rutaBase = ruta(runId, tipo);
        String rutaAcciones = rutaBase + "/actions";
        long limite = System.currentTimeMillis() + LIMITE_MS;
        JsonObject r;
        try {
            r = enviarPost(rutaAcciones, cuerpo.toString());
        } catch (IOException | ErrorHttp e) {
            if (!esPasajero(e)) throw e;
            r = recuperar(rutaAcciones, cuerpo, limite);
        }
        if (enCurso(r)) {
            r = esperarResultado(rutaAcciones, r.get("actionId").getAsLong(), limite);
        }
        confirmadas.put(rutaAcciones, r.get("actionId").getAsLong());
        return new RespuestaAccion(
                leerTexto(r, "actionStatus"),
                leerTexto(r, "reasonCode"),
                parsearControl(r.getAsJsonObject("control")));
    }

    public LecturaSensor leer(String runId, int tipo, String sensor)
            throws IOException, InterruptedException {
        JsonObject r = leerConReintentos(ruta(runId, tipo) + "/perceptions/" + sensor);
        return new LecturaSensor(
                sensor,
                parsearMapa(r.getAsJsonObject("value")),
                parsearControl(r.getAsJsonObject("control")));
    }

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

    /** Averigua qué pasó con una acción sin respuesta, para no aplicarla dos veces. */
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

    /** Consulta GET /actions/{actionId} hasta que la acción deje de estar STARTED. */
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

    /** Última acción registrada si es posterior a la confirmada y coincide el input; si no, null. */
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

    private boolean enCurso(JsonObject accion) {
        return "STARTED".equals(leerTexto(accion, "actionStatus"));
    }

    /** Fallo de red, resultado sin confirmar u operación en curso: merece la pena esperar. */
    private static boolean esPasajero(Exception e) {
        if (!(e instanceof ErrorHttp http)) return true;
        String mensaje = e.getMessage();
        return http.estado() >= 500 || (mensaje != null && mensaje.contains("RUN_BUSY"));
    }

    private static String ruta(String runId, int tipo) {
        return "/runs/" + runId + "/agents/" + tipo;
    }
}
