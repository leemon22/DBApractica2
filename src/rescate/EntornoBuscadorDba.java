package rescate;

import base.LecturaSensor;
import base.RespuestaAccion;

import grid.Direccion;
import grid.Posicion;
import grid.SensoresGrid;

import java.io.IOException;
import java.util.EnumSet;
import java.util.Set;

/** Sensores y movimientos del buscador en DBA Lab. */
final class EntornoBuscadorDba extends EntornoBuscador {

    private static final String[] MOVIMIENTOS = {"north", "east", "south", "west"};

    private final ClienteRescate cliente;
    private final int tipo;
    private final boolean tieneEnergia;

    private Posicion posicionActual;
    private String modoEnergia = "UNLIMITED";
    private int energiaRestante = Integer.MAX_VALUE;
    private boolean sincronizado;
    private boolean posicionOficialConfirmada;

    EntornoBuscadorDba(ClienteRescate cliente, int tipo) {
        this(cliente, tipo, true);
    }

    EntornoBuscadorDba(ClienteRescate cliente, int tipo, boolean tieneEnergia) {
        super(cliente, new VistaResumen());
        this.cliente = cliente;
        this.tipo = tipo;
        this.tieneEnergia = tieneEnergia;
    }

    @Override
    public void unirse(String runId) throws IOException, InterruptedException {
        this.runId = runId;
        this.sincronizado = false;
        this.posicionOficialConfirmada = false;
        this.posicionActual = null;
        this.modoEnergia = "UNLIMITED";
        this.energiaRestante = Integer.MAX_VALUE;
        estadoActual = cliente.consultarEstado(runId);
        visualizador.mostrarInicio(runId, estadoActual);
    }

    @Override
    public SensoresGrid leerSensores() throws IOException, InterruptedException {
        Set<Direccion> bloqueadas;
        if (!sincronizado) {
            posicionActual = leerPosicion();
            bloqueadas = leerBumpers();
            actualizarEnergia();
            sincronizado = true;
            posicionOficialConfirmada = true;
        } else if (posicionActual.equals(objetivo)) {
            if (!posicionOficialConfirmada) {
                posicionActual = leerPosicion();
                posicionOficialConfirmada = true;
            }
            if (posicionActual.equals(objetivo)) {
                bloqueadas = EnumSet.noneOf(Direccion.class);
            } else {
                sincronizado = false;
                bloqueadas = leerBumpers();
                actualizarEnergia();
                sincronizado = true;
            }
        } else {
            bloqueadas = leerBumpers();
        }

        SensoresGrid sensores =
                new SensoresGrid(
                        posicionActual, objetivo, bloqueadas, modoEnergia, energiaRestante);
        visualizador.mostrarPercepcion(sensores);
        return sensores;
    }

    @Override
    public void ejecutarAccion(Direccion accion) throws IOException, InterruptedException {
        RespuestaAccion respuesta;
        try {
            respuesta =
                    cliente.actuar(
                            runId, tipo, "grid.move." + MOVIMIENTOS[accion.ordinal()], null);
        } catch (IOException | InterruptedException | RuntimeException e) {
            sincronizado = false;
            throw e;
        }
        estadoActual = respuesta.control();
        visualizador.mostrarAccion(accion, respuesta.actionStatus(), estadoActual);
        if (!respuesta.isAplicada()) {
            sincronizado = false;
            throw new IllegalStateException(
                    "Movimiento rechazado: " + respuesta.motivo().orElse("sin motivo"));
        }
        if (posicionActual != null) {
            posicionActual = posicionActual.mover(accion);
        } else {
            sincronizado = false;
        }
        posicionOficialConfirmada = false;
        if ("FINITE".equals(modoEnergia)) {
            energiaRestante = Math.max(0, energiaRestante - 1);
        }
    }

    private Posicion leerPosicion() throws IOException, InterruptedException {
        LecturaSensor pos = leer("grid.position");
        return new Posicion(pos.getInt("x"), pos.getInt("y"));
    }

    private Set<Direccion> leerBumpers() throws IOException, InterruptedException {
        LecturaSensor muros = leer("grid.bumpers");
        Set<Direccion> bloqueadas = EnumSet.noneOf(Direccion.class);
        for (Direccion d : Direccion.values()) {
            if (muros.getBoolean(MOVIMIENTOS[d.ordinal()])) bloqueadas.add(d);
        }
        return bloqueadas;
    }

    private void actualizarEnergia() throws IOException, InterruptedException {
        if (!tieneEnergia) {
            modoEnergia = "UNLIMITED";
            energiaRestante = Integer.MAX_VALUE;
            return;
        }
        LecturaSensor energia = leer("grid.energy");
        modoEnergia = energia.getString("mode");
        // Sin límite de energía, la API no envía remaining.
        energiaRestante =
                modoEnergia.equals("FINITE") ? energia.getInt("remaining") : Integer.MAX_VALUE;
    }

    /** Si el run ha terminado, se deja de leer. */
    private LecturaSensor leer(String sensor) throws IOException, InterruptedException {
        LecturaSensor lectura = cliente.leer(runId, tipo, sensor);
        estadoActual = lectura.control();
        if (!isActivo()) {
            throw new IllegalStateException(
                    "Run terminado: " + estadoActual.motivo().orElse("sin motivo"));
        }
        return lectura;
    }
}
