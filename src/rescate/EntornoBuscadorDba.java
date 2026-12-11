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

    EntornoBuscadorDba(ClienteRescate cliente, int tipo) {
        super(cliente, new VistaResumen());
        this.cliente = cliente;
        this.tipo = tipo;
    }

    @Override
    public void unirse(String runId) throws IOException, InterruptedException {
        this.runId = runId;
        estadoActual = cliente.consultarEstado(runId);
        visualizador.mostrarInicio(runId, estadoActual);
    }

    @Override
    public SensoresGrid leerSensores() throws IOException, InterruptedException {
        LecturaSensor pos = leer("grid.position");
        LecturaSensor muros = leer("grid.bumpers");
        LecturaSensor energia = leer("grid.energy");

        Set<Direccion> bloqueadas = EnumSet.noneOf(Direccion.class);
        for (Direccion d : Direccion.values()) {
            if (muros.getBoolean(MOVIMIENTOS[d.ordinal()])) bloqueadas.add(d);
        }
        String modo = energia.getString("mode");
        // Sin límite de energía, la API no envía remaining.
        int restante = modo.equals("FINITE") ? energia.getInt("remaining") : Integer.MAX_VALUE;
        SensoresGrid sensores =
                new SensoresGrid(
                        new Posicion(pos.getInt("x"), pos.getInt("y")),
                        objetivo,
                        bloqueadas,
                        modo,
                        restante);
        visualizador.mostrarPercepcion(sensores);
        return sensores;
    }

    @Override
    public void ejecutarAccion(Direccion accion) throws IOException, InterruptedException {
        RespuestaAccion respuesta =
                cliente.actuar(runId, tipo, "grid.move." + MOVIMIENTOS[accion.ordinal()], null);
        estadoActual = respuesta.control();
        visualizador.mostrarAccion(accion, respuesta.actionStatus(), estadoActual);
        if (!respuesta.isAplicada()) {
            throw new IllegalStateException(
                    "Movimiento rechazado: " + respuesta.motivo().orElse("sin motivo"));
        }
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
