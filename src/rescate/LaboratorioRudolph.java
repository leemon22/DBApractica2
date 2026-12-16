package rescate;

import java.io.IOException;

/**
 * Operaciones de DBA Lab con el rol RUDOLPH. La implementación real es {@link LaboratorioDba}; las
 * pruebas usan otra en memoria.
 */
public interface LaboratorioRudolph {

    /** next-objective FIRST y lectura de grid.rescue.objective. Solo una vez por run. */
    Objetivo primerObjetivo(String runId) throws IOException, InterruptedException, FalloMision;

    /** next-objective CONFIRM del reno indicado y lectura del siguiente objetivo. */
    Objetivo confirmarRecogida(String runId, int idReno)
            throws IOException, InterruptedException, FalloMision;
}
