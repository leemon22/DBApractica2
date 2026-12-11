package rescate;

import base.BucleAgentico;
import base.Politica;

import grid.Direccion;
import grid.SensoresGrid;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Lo que los agentes necesitan de fuera. JADE crea los agentes sin argumentos, así que el lanzador
 * deja aquí el contexto antes de arrancarlos.
 *
 * @param retoId mapa: 20 (100x100), 21 (1.000x1.000) o 22 (10.000x10.000)
 * @param santa operaciones de Santa en DBA Lab
 * @param rudolph operaciones de Rudolph en DBA Lab
 * @param entornoBuscador crea el entorno del buscador, uno por run
 * @param politica crea la política de navegación, una por destino
 * @param maxIntentos candidaturas que hace Santa si el sorteo la rechaza
 * @param delayMs pausa por ciclo del bucle agéntico
 */
public record ContextoRescate(
        long retoId,
        LaboratorioSanta santa,
        LaboratorioRudolph rudolph,
        Supplier<EntornoBuscador> entornoBuscador,
        Supplier<Politica<SensoresGrid, Direccion>> politica,
        int maxIntentos,
        long delayMs) {

    public static final int INTENTOS_PREDETERMINADOS = 20;
    public static final long DELAY_MS = BucleAgentico.DELAY_PREDETERMINADO_MS;

    private static volatile ContextoRescate actual;

    public static void instalar(ContextoRescate contexto) {
        actual = Objects.requireNonNull(contexto);
    }

    public static ContextoRescate actual() {
        if (actual == null) throw new IllegalStateException("Falta instalar el ContextoRescate");
        return actual;
    }
}
