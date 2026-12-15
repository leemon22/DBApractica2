package rescate;

import base.Configuracion;
import base.EstadoControl;
import base.LecturaSensor;
import base.RespuestaAccion;

import com.google.gson.JsonObject;

import grid.Posicion;

import java.io.IOException;
import java.util.Map;

/**
 * Adaptador real de DBA Lab para la misión de rescate. Implementa las operaciones de Santa y
 * Rudolph y construye el entorno del buscador a partir de los roles descubiertos en el reto.
 */
public class LaboratorioDba implements LaboratorioSanta, LaboratorioRudolph {

    // Cliente HTTP compartido para las rutas de rescate y recuperación
    private final ClienteRescate cliente;
    // Identificadores de participante (agentTypeId) descubiertos en GET /challenges/{id}
    private final int santa;
    private final int rudolph;
    private final int buscador;
    // Indica si el rol PRINCIPAL anuncia el sensor grid.energy en el reto
    private final boolean buscadorTieneEnergia;

    /** Descubre y valida los tres roles del reto sin iniciar ningún run. */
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

    /** Extrae un rol obligatorio del detalle del reto o falla con un diagnóstico claro. */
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

    /** Crea el entorno de navegación específico para el buscador (rol PRINCIPAL). */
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

    /** Solicita un nuevo run en DBA Lab para el reto indicado (rol SANTA). */
    @Override
    public EstadoControl crearRun(long retoId) throws IOException, InterruptedException {
        return cliente.iniciarRun(retoId);
    }

    /** Ejecuta la validación del candidato voluntario una única vez por run (rol SANTA). */
    @Override
    public EstadoControl validar(String runId) throws IOException, InterruptedException {
        return cliente.actuar(runId, santa, "grid.rescue.validate", null).control();
    }

    /** Solicita la comprobación final de la entrega en la cabaña (rol SANTA). */
    @Override
    public EstadoControl entregar(String runId) throws IOException, InterruptedException {
        return cliente.actuar(runId, santa, "grid.rescue.deliver", null).control();
    }

    /** Abandona el run si continúa activo para no dejar partidas abiertas en el laboratorio. */
    @Override
    public void cerrarRun(String runId) throws IOException, InterruptedException {
        if (cliente.consultarEstado(runId).isActivo()) cliente.cerrarRun(runId);
    }

    /** Activa el primer reno de la misión y devuelve sus coordenadas (rol RUDOLPH). */
    @Override
    public Objetivo primerObjetivo(String runId)
            throws IOException, InterruptedException, FalloMision {
        JsonObject request = new JsonObject();
        request.addProperty("kind", "FIRST");
        return avanzar(runId, request);
    }

    /** Confirma la recogida del reno actual y habilita el siguiente destino o la cabaña. */
    @Override
    public Objetivo confirmarRecogida(String runId, int idReno)
            throws IOException, InterruptedException, FalloMision {
        JsonObject request = new JsonObject();
        request.addProperty("kind", "CONFIRM");
        request.addProperty("objectiveId", idReno);
        return avanzar(runId, request);
    }

    /** Ejecuta next-objective como Rudolph y consulta el objetivo activo resultante. */
    private Objetivo avanzar(String runId, JsonObject request)
            throws IOException, InterruptedException, FalloMision {
        RespuestaAccion respuesta =
                cliente.actuar(runId, rudolph, "grid.rescue.next-objective", request);
        // Una acción aplicada también puede haber hecho fracasar el run.
        if (!respuesta.isAplicada() || !respuesta.control().isActivo()) {
            String motivo = respuesta.control().motivo().orElse(respuesta.reasonCode());
            throw new FalloMision(String.valueOf(motivo));
        }

        // Consultar el objetivo recién activado comprobando que el run siga activo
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
