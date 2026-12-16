package rescate;

import base.EstadoControl;

import java.io.IOException;

/**
 * Operaciones de DBA Lab con el rol SANTA. La implementación real es {@link LaboratorioDba}; las
 * pruebas usan otra en memoria.
 */
public interface LaboratorioSanta {

    /** POST /runs. El estado devuelto contiene el runId. */
    EstadoControl crearRun(long retoId) throws IOException, InterruptedException;

    /** grid.rescue.validate. ACTIVE significa candidato aceptado. Solo se llama una vez por run. */
    EstadoControl validar(String runId) throws IOException, InterruptedException;

    /** grid.rescue.deliver. Éxito: SUCCEEDED con motivo RESCUE_DELIVERED. */
    EstadoControl entregar(String runId) throws IOException, InterruptedException;

    /** POST /runs/{runId}/close, para no dejar abierto un run abandonado. */
    void cerrarRun(String runId) throws IOException, InterruptedException;
}
