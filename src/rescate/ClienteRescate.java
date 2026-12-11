package rescate;

import base.ClienteHttpDba;
import base.Configuracion;
import base.LecturaSensor;
import base.RespuestaAccion;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Añade al cliente de la P2 las rutas por participante (/runs/{run}/agents/{tipo}/...). */
public class ClienteRescate extends ClienteHttpDba {

    public ClienteRescate(Configuracion config) {
        super(config);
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
        JsonObject r = enviarPost(ruta(runId, tipo) + "/actions", cuerpo.toString());
        return new RespuestaAccion(
                leerTexto(r, "actionStatus"),
                leerTexto(r, "reasonCode"),
                parsearControl(r.getAsJsonObject("control")));
    }

    public LecturaSensor leer(String runId, int tipo, String sensor)
            throws IOException, InterruptedException {
        JsonObject r = enviarPost(ruta(runId, tipo) + "/perceptions/" + sensor, "");
        return new LecturaSensor(
                sensor,
                parsearMapa(r.getAsJsonObject("value")),
                parsearControl(r.getAsJsonObject("control")));
    }

    private static String ruta(String runId, int tipo) {
        return "/runs/" + runId + "/agents/" + tipo;
    }
}
