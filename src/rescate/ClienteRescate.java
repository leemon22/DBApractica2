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

    /** Identificador y sensores de un rol, tal como los anuncia GET /challenges/{id}. */
    public record Participante(int agentTypeId, Set<String> sensorCodes) {}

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
                        new Participante(agentTypeId, leerConjunto(datos, "sensorCodes")));
            }
        }
        return Map.copyOf(participantes);
    }

    /** Convierte un array JSON de códigos en un conjunto inmutable. */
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
            r = recuperar(rutaAcciones, cuerpo.toString(), limite);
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
     * Averigua qué pasó con una acción cuya respuesta se perdió. Repetirla sin más podría aplicarla
     * dos veces, así que pregunta por la última acción registrada y solo la reenvía si, tras varias
     * consultas, no consta en DBA Lab.
     *
     * @return la acción registrada, que todavía puede estar en curso
     */
    private JsonObject recuperar(String rutaAcciones, String cuerpo, long limite)
            throws IOException, InterruptedException {
        System.err.println("Acción sin respuesta, se consulta su resultado: " + cuerpo);
        int consultas = 0;
        while (System.currentTimeMillis() < limite) {
            if (pausaMs > 0) Thread.sleep(pausaMs);
            try {
                JsonObject ultima = consultarUltima(rutaAcciones);
                if (ultima != null) return ultima;
                consultas++;
                if (consultas % CONSULTAS_ANTES_DE_REPETIR == 0) {
                    return enviarPost(rutaAcciones, cuerpo);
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
     * Última acción registrada, si es posterior a la última confirmada; null si la pendiente no ha
     * llegado a DBA Lab. Basta con el número: cada rol lo usa un solo agente, que no envía otra
     * acción hasta resolver la anterior.
     */
    private JsonObject consultarUltima(String rutaAcciones)
            throws IOException, InterruptedException {
        try {
            JsonObject ultima = enviarGet(rutaAcciones + "/last");
            long id = ultima.get("actionId").getAsLong();
            return id > confirmadas.getOrDefault(rutaAcciones, 0L) ? ultima : null;
        } catch (ErrorHttp e) {
            if (e.estado() == 404) return null; // el rol aún no ha hecho ninguna acción
            throw e;
        }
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
