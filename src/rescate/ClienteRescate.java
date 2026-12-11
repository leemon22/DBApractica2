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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Añade al cliente de la P2 las rutas por participante (/runs/{run}/agents/{tipo}/...) y la
 * recuperación ante cortes: una lectura se repite; una acción, solo si consta que no se registró.
 */
public class ClienteRescate extends ClienteHttpDba {

    private static final long PAUSA_MS = 2_000;
    private static final long LIMITE_MS = 240_000; // El run caduca a los 5 minutos sin acciones.
    private static final int CONSULTAS_ANTES_DE_REPETIR = 3;

    /** Última acción confirmada de cada participante: ruta de acciones -> actionId. */
    private final Map<String, Long> confirmadas = new ConcurrentHashMap<>();

    public ClienteRescate(Configuracion config) {
        super(config);
    }

    public ClienteRescate(String baseUrl, String token) {
        super(baseUrl, token);
    }

    /** GET /challenges/{id}: agentTypeId de cada rol (SANTA, PRINCIPAL y RUDOLPH). */
    public Map<String, Integer> getRoles(long retoId) throws IOException, InterruptedException {
        Map<String, Integer> roles = new HashMap<>();
        for (JsonElement agente : enviarGet("/challenges/" + retoId).getAsJsonArray("agents")) {
            JsonObject datos = agente.getAsJsonObject();
            roles.put(
                    datos.get("roleCode").getAsString(), datos.get("agentTypeId").getAsInt());
        }
        return roles;
    }

    /** El request es opcional: solo lo llevan las acciones de Rudolph. */
    public RespuestaAccion actuar(String runId, int tipo, String accion, JsonObject request)
            throws IOException, InterruptedException {
        JsonObject cuerpo = new JsonObject();
        cuerpo.addProperty("actionCode", accion);
        if (request != null) cuerpo.add("request", request);
        String ruta = ruta(runId, tipo) + "/actions";
        JsonObject r;
        try {
            r = enviarPost(ruta, cuerpo.toString());
            if (enCurso(r)) r = recuperar(ruta, cuerpo.toString());
        } catch (IOException | ErrorHttp e) {
            if (!esPasajero(e)) throw e;
            r = recuperar(ruta, cuerpo.toString());
        }
        confirmadas.put(ruta, r.get("actionId").getAsLong());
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
                Thread.sleep(PAUSA_MS);
            }
        }
    }

    /** Averigua qué pasó con una acción sin respuesta, para no aplicarla dos veces. */
    private JsonObject recuperar(String ruta, String cuerpo)
            throws IOException, InterruptedException {
        System.err.println("Acción sin respuesta, se consulta su resultado: " + cuerpo);
        long limite = System.currentTimeMillis() + LIMITE_MS;
        int sinRegistro = 0;
        while (System.currentTimeMillis() < limite) {
            Thread.sleep(PAUSA_MS);
            try {
                JsonObject ultima = consultarUltima(ruta);
                if (ultima != null) {
                    if (!enCurso(ultima)) return ultima;
                } else if (++sinRegistro >= CONSULTAS_ANTES_DE_REPETIR) {
                    sinRegistro = 0;
                    JsonObject r = enviarPost(ruta, cuerpo);
                    if (!enCurso(r)) return r;
                }
            } catch (IOException | ErrorHttp e) {
                if (!esPasajero(e)) throw e;
            }
        }
        throw new IOException("DBA Lab no responde");
    }

    /** Última acción registrada si es posterior a la confirmada; null si no llegó al servidor. */
    private JsonObject consultarUltima(String ruta) throws IOException, InterruptedException {
        try {
            JsonObject ultima = enviarGet(ruta + "/last");
            long id = ultima.get("actionId").getAsLong();
            return id > confirmadas.getOrDefault(ruta, 0L) ? ultima : null;
        } catch (ErrorHttp e) {
            if (e.estado() == 404) return null;
            throw e;
        }
    }

    private static boolean enCurso(JsonObject accion) {
        return "STARTED".equals(accion.get("actionStatus").getAsString());
    }

    /** Fallo de red, resultado sin confirmar u operación en curso: merece la pena esperar. */
    private static boolean esPasajero(Exception e) {
        if (!(e instanceof ErrorHttp http)) return true;
        return http.estado() >= 500 || e.getMessage().contains("RUN_BUSY");
    }

    private static String ruta(String runId, int tipo) {
        return "/runs/" + runId + "/agents/" + tipo;
    }
}
