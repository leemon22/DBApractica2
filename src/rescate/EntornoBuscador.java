package rescate;

import base.ClienteHttpDba;
import base.Entorno;
import base.Visualizador;

import grid.Direccion;
import grid.Posicion;
import grid.SensoresGrid;

import java.io.IOException;

/**
 * Entorno del buscador (rol PRINCIPAL). No crea el run: se une al de Santa. El destino no se lee de
 * un sensor: lo fija el protocolo con lo que dice Rudolph. La implementación real va en la capa de
 * DBA Lab.
 */
public abstract class EntornoBuscador extends Entorno<SensoresGrid, Direccion> {

    protected Posicion objetivo;

    protected EntornoBuscador(
            ClienteHttpDba cliente, Visualizador<SensoresGrid, Direccion> visualizador) {
        super(cliente, visualizador);
    }

    /** Usa un run ya validado. Debe dejar estadoActual con el estado oficial. */
    public abstract void unirse(String runId) throws IOException, InterruptedException;

    public void fijarObjetivo(Posicion objetivo) {
        this.objetivo = objetivo;
    }

    /** El run es de Santa. */
    @Override
    public final void iniciarRun() {
        throw new UnsupportedOperationException("El buscador no crea el run: se une al de Santa");
    }

    /** El run es de Santa: el buscador nunca lo cierra. */
    @Override
    public final void cerrarRun() {}
}
