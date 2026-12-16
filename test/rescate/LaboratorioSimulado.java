package rescate;

import base.ClienteHttpDba;
import base.EstadoControl;
import base.EstadoControl.RunStatus;
import base.Visualizador;
import base.InfoReto;

import grid.Direccion;
import grid.Posicion;
import grid.SensoresGrid;

import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** DBA Lab en memoria con las reglas del rescate. Sin red, sin token y sin gastar runs. */
final class LaboratorioSimulado implements LaboratorioSanta, LaboratorioRudolph {

    static final int LADO = 100;

    private final boolean[][] muro = new boolean[LADO][LADO];
    private final List<Posicion> renos;
    private final Posicion cabana = new Posicion(50, 50);
    private int rechazosPendientes;
    private final boolean fallarEnPrimeraRecogida;
    private final int movimientosHastaCierre;

    int runsCreados;
    int cierres;
    int movimientos;
    Posicion posicion = new Posicion(0, 0);
    private boolean validado;
    private int siguiente = -1; // -1: sin activar; 8: cabaña
    private RunStatus estado = RunStatus.UNKNOWN;
    private String motivo;

    LaboratorioSimulado(int rechazos, boolean fallarEnPrimeraRecogida, int movimientosHastaCierre) {
        this.rechazosPendientes = rechazos;
        this.fallarEnPrimeraRecogida = fallarEnPrimeraRecogida;
        this.movimientosHastaCierre = movimientosHastaCierre;
        Random azar = new Random(7);
        // Muros cortos y separados: aquí se prueba el protocolo, no la navegación.
        for (int x = 5; x < LADO - 5; x += 8)
            for (int y = 5; y < LADO - 5; y += 8)
                if (azar.nextBoolean()) for (int k = 0; k < 4; k++) muro[x][y + k - 1] = true;
        renos =
                List.of(
                        new Posicion(0, 20), new Posicion(90, 20), new Posicion(90, 90),
                        new Posicion(10, 90), new Posicion(10, 10), new Posicion(60, 10),
                        new Posicion(60, 70), new Posicion(60, 70)); // dos en la misma celda
    }

    @Override
    public synchronized EstadoControl crearRun(long retoId) {
        runsCreados++;
        validado = false;
        siguiente = -1;
        posicion = new Posicion(0, 0);
        estado = RunStatus.ACTIVE;
        motivo = null;
        return control();
    }

    @Override
    public synchronized EstadoControl validar(String runId) {
        comprobarRun(runId);
        if (validado) return terminar(RunStatus.FAILED, "RESCUE_OUT_OF_SEQUENCE");
        if (rechazosPendientes-- > 0)
            return terminar(RunStatus.FAILED, "RESCUE_CANDIDATE_REJECTED");
        validado = true;
        return control();
    }

    @Override
    public synchronized EstadoControl entregar(String runId) {
        comprobarRun(runId);
        boolean correcta = siguiente == renos.size() && posicion.equals(cabana);
        return correcta
                ? terminar(RunStatus.SUCCEEDED, "RESCUE_DELIVERED")
                : terminar(RunStatus.FAILED, "RESCUE_WRONG_POSITION");
    }

    @Override
    public synchronized void cerrarRun(String runId) {
        comprobarRun(runId);
        cierres++;
        terminar(RunStatus.INTERRUPTED, "STUDENT_ABANDONED");
    }

    @Override
    public synchronized Objetivo primerObjetivo(String runId) throws FalloMision {
        comprobarRun(runId);
        if (!validado || siguiente != -1) fallar("RESCUE_OUT_OF_SEQUENCE");
        siguiente = 0;
        return objetivo();
    }

    @Override
    public synchronized Objetivo confirmarRecogida(String runId, int idReno) throws FalloMision {
        comprobarRun(runId);
        if (siguiente < 0 || siguiente >= renos.size() || idReno != siguiente + 1)
            fallar("RESCUE_OUT_OF_SEQUENCE");
        if (fallarEnPrimeraRecogida || !posicion.equals(renos.get(siguiente)))
            fallar("RESCUE_WRONG_POSITION");
        siguiente++;
        return objetivo();
    }

    EntornoBuscador entornoBuscador() {
        return new EntornoSimulado();
    }

    synchronized RunStatus estado() {
        return estado;
    }

    synchronized String motivo() {
        return motivo;
    }

    private Objetivo objetivo() {
        return siguiente < renos.size()
                ? new Objetivo(Objetivo.Tipo.REINDEER, siguiente + 1, renos.get(siguiente))
                : new Objetivo(Objetivo.Tipo.CABIN, 9, cabana);
    }

    private EstadoControl control() {
        return new EstadoControl(String.valueOf(runsCreados), estado, motivo);
    }

    private EstadoControl terminar(RunStatus nuevo, String causa) {
        estado = nuevo;
        motivo = causa;
        return control();
    }

    private void fallar(String causa) throws FalloMision {
        terminar(RunStatus.FAILED, causa);
        throw new FalloMision(causa);
    }

    private void comprobarRun(String runId) {
        if (!String.valueOf(runsCreados).equals(runId) || estado != RunStatus.ACTIVE)
            throw new IllegalStateException("409 RUN_NOT_ACTIVE");
    }

    private final class EntornoSimulado extends EntornoBuscador {
        EntornoSimulado() {
            super(new ClienteHttpDba("http://simulado.invalid", "ficticio"), new SinVista());
        }

        @Override
        public void unirse(String id) {
            synchronized (LaboratorioSimulado.this) {
                runId = id;
                mapa.olvidar();
                estadoActual = control();
            }
        }

        @Override
        public SensoresGrid leerSensores() {
            synchronized (LaboratorioSimulado.this) {
                if (!validado) terminar(RunStatus.FAILED, "RESCUE_VALIDATION_REQUIRED");
                estadoActual = control();
                Set<Direccion> bloqueadas = EnumSet.noneOf(Direccion.class);
                for (Direccion d : Direccion.values()) if (!libre(posicion.mover(d))) bloqueadas.add(d);
                return new SensoresGrid(posicion, objetivo, bloqueadas, "UNLIMITED", 0);
            }
        }

        @Override
        public void ejecutarAccion(Direccion accion) {
            synchronized (LaboratorioSimulado.this) {
                comprobarRun(runId);
                if (!libre(posicion.mover(accion)))
                    throw new IllegalStateException("Movimiento rechazado");
                posicion = posicion.mover(accion);
                if (++movimientos == movimientosHastaCierre)
                    terminar(RunStatus.EXPIRED, "TIMEOUT");
                estadoActual = control();
            }
        }

        private boolean libre(Posicion p) {
            return p.x() >= 0 && p.y() >= 0 && p.x() < LADO && p.y() < LADO && !muro[p.x()][p.y()];
        }
    }

    private static final class SinVista implements Visualizador<SensoresGrid, Direccion> {
        @Override public void mostrarRetoEncontrado(InfoReto reto) {}
        @Override public void mostrarInicio(String runId, EstadoControl estado) {}
        @Override public void mostrarPercepcion(SensoresGrid sensores) {}
        @Override public void mostrarAccion(Direccion a, String r, EstadoControl e) {}
        @Override public void mostrarCierre(String runId) {}
        @Override public void mostrarFin(EstadoControl estadoFinal) {}
    }
}
