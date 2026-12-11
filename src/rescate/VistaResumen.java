package rescate;

import base.EstadoControl;
import base.InfoReto;
import base.Visualizador;

import grid.Direccion;
import grid.SensoresGrid;

/** Presentación mínima por consola: una línea cada cierto número de movimientos. */
final class VistaResumen implements Visualizador<SensoresGrid, Direccion> {

    private static final int CADA = 100;

    private int movimientos;
    private SensoresGrid ultimos;

    @Override
    public void mostrarInicio(String runId, EstadoControl estado) {
        System.out.println("Run " + runId + ": " + estado.runStatus());
    }

    @Override
    public void mostrarPercepcion(SensoresGrid sensores) {
        ultimos = sensores;
    }

    @Override
    public void mostrarAccion(Direccion accion, String resultado, EstadoControl nuevoEstado) {
        if (++movimientos % CADA != 0) return;
        System.out.printf(
                "%d movimientos, en %s hacia %s, energía %s %d%n",
                movimientos,
                ultimos.posicion(),
                ultimos.objetivo(),
                ultimos.modoEnergia(),
                ultimos.energiaRestante());
    }

    @Override
    public void mostrarRetoEncontrado(InfoReto reto) {}

    @Override
    public void mostrarCierre(String runId) {}

    @Override
    public void mostrarFin(EstadoControl estadoFinal) {}
}
