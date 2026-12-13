package rescate;

import base.Configuracion;
import base.EstadoControl;
import base.LecturaSensor;
import base.RespuestaAccion;

import com.google.gson.JsonObject;

import grid.Posicion;

import java.io.IOException;
import java.util.Map;

/** DBA Lab de verdad: operaciones de Santa y Rudolph, y el entorno del buscador. */
public class LaboratorioDba implements LaboratorioSanta, LaboratorioRudolph {

    private final ClienteRescate cliente;
    private final int santa;
    private final int rudolph;
    private final int buscador;
    private final boolean buscadorTieneEnergia;

    /** Descubre los participantes del reto; no crea ningún run. */
    public LaboratorioDba(ClienteRescate cliente, long retoId)
            throws IOException, InterruptedException {
        this.cliente = cliente;
        var participantes = cliente.getParticipantes(retoId);
        santa = exigirRol(participantes, "SANTA", retoId).agentTypeId();
        rudolph = exigirRol(participantes, "RUDOLPH", retoId).agentTypeId();
        var principal = exigirRol(participantes, "PRINCIPAL", retoId);
        buscador = principal.agentTypeId();
        buscadorTieneEnergia = principal.sensorCodes().contains("grid.energy");
    }

    private static ClienteRescate.Participante exigirRol(
            Map<String, ClienteRescate.Participante> participantes,
            String rol,
            long retoId) {
        var participante = participantes.get(rol);
        if (participante == null) {
            throw new IllegalStateException("Falta el rol " + rol + " en el reto " + retoId);
        }
        return participante;
    }

    public EntornoBuscador entornoBuscador() {
        return new EntornoBuscadorDba(cliente, buscador, buscadorTieneEnergia);
    }

    /** Resuelve el reto desde la propiedad dba.challenge.id o DBA_CHALLENGE_ID. */
    public static long resolverReto(Configuracion config) {
        String prop = System.getProperty("dba.challenge.id");
        if (prop != null && !prop.isBlank()) {
            return Long.parseLong(prop.trim());
        }
        return config.getChallengeId()
                .orElseThrow(() -> new IllegalStateException("Falta el mapa (DBA_CHALLENGE_ID)"));
    }

    /** Crea una conexión independiente leyendo config.properties y el mapa configurado. */
    public static LaboratorioDba desdeConfiguracion() throws IOException, InterruptedException {
        Configuracion config = new Configuracion();
        return new LaboratorioDba(new ClienteRescate(config), resolverReto(config));
    }

    @Override
    public EstadoControl crearRun(long retoId) throws IOException, InterruptedException {
        return cliente.iniciarRun(retoId);
    }

    @Override
    public EstadoControl validar(String runId) throws IOException, InterruptedException {
        return cliente.actuar(runId, santa, "grid.rescue.validate", null).control();
    }

    @Override
    public EstadoControl entregar(String runId) throws IOException, InterruptedException {
        return cliente.actuar(runId, santa, "grid.rescue.deliver", null).control();
    }

    @Override
    public void cerrarRun(String runId) throws IOException, InterruptedException {
        if (cliente.consultarEstado(runId).isActivo()) cliente.cerrarRun(runId);
    }

    @Override
    public Objetivo primerObjetivo(String runId)
            throws IOException, InterruptedException, FalloMision {
        JsonObject request = new JsonObject();
        request.addProperty("kind", "FIRST");
        return avanzar(runId, request);
    }

    @Override
    public Objetivo confirmarRecogida(String runId, int idReno)
            throws IOException, InterruptedException, FalloMision {
        JsonObject request = new JsonObject();
        request.addProperty("kind", "CONFIRM");
        request.addProperty("objectiveId", idReno);
        return avanzar(runId, request);
    }

    private Objetivo avanzar(String runId, JsonObject request)
            throws IOException, InterruptedException, FalloMision {
        RespuestaAccion respuesta =
                cliente.actuar(runId, rudolph, "grid.rescue.next-objective", request);
        // Una acción aplicada también puede haber hecho fracasar el run.
        if (!respuesta.isAplicada() || !respuesta.control().isActivo()) {
            String motivo = respuesta.control().motivo().orElse(respuesta.reasonCode());
            throw new FalloMision(String.valueOf(motivo));
        }
        LecturaSensor lectura = cliente.leer(runId, rudolph, "grid.rescue.objective");
        if (!lectura.control().isActivo()) {
            throw new FalloMision(lectura.control().motivo().orElse("RUN_NOT_ACTIVE"));
        }
        String kind = lectura.getString("kind");
        if ("NONE".equals(kind)) {
            throw new FalloMision("Sin objetivo activo");
        }
        return new Objetivo(
                Objetivo.Tipo.valueOf(kind),
                lectura.getInt("id"),
                new Posicion(lectura.getInt("x"), lectura.getInt("y")));
    }
}
