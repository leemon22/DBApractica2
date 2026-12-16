package rescate;

import base.LecturaSensor;
import base.RespuestaAccion;

import grid.Direccion;
import grid.Posicion;
import grid.SensoresGrid;

import java.io.IOException;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * Entorno del buscador (rol PRINCIPAL) conectado a DBA Lab. Casi todo el tiempo de la misión se va
 * en peticiones HTTP, así que hace las mínimas:
 *
 * <ul>
 *   <li>La posición y la energía se calculan en local tras cada movimiento aplicado.
 *   <li>Los bumpers solo se leen en celdas nuevas; en las ya visitadas se usan los del mapa.
 *   <li>La posición oficial se confirma siempre al llegar a un destino.
 * </ul>
 */
final class EntornoBuscadorDba extends EntornoBuscador {

    // Traducción de Direccion (N, E, S, O) a sufijos REST de DBA Lab
    private static final String[] MOVIMIENTOS = {"north", "east", "south", "west"};

    private final ClienteRescate cliente;
    private final int tipo;
    private final boolean tieneEnergia;

    // Copia local del estado del agente en DBA Lab
    private Posicion posicionActual;
    private String modoEnergia = "UNLIMITED";
    private int energiaRestante = Integer.MAX_VALUE;

    // Si la copia local es fiable; deja de serlo al unirse a un run o si falla un movimiento
    private boolean sincronizado;
    // Si la posición actual la ha dado DBA Lab, y no un cálculo local
    private boolean posicionConfirmada;

    /** Construye el entorno del buscador indicando si el reto expone grid.energy. */
    EntornoBuscadorDba(ClienteRescate cliente, int tipo, boolean tieneEnergia) {
        super(cliente, new VistaResumen());
        this.cliente = cliente;
        this.tipo = tipo;
        this.tieneEnergia = tieneEnergia;
    }

    /** Se une al run creado por Santa: olvida lo anterior y consulta el estado oficial. */
    @Override
    public void unirse(String runId) throws IOException, InterruptedException {
        this.runId = runId;
        sincronizado = false;
        mapa.olvidar();
        estadoActual = cliente.consultarEstado(runId);
        visualizador.mostrarInicio(runId, estadoActual);
    }

    /** Devuelve las percepciones del paso actual con las peticiones imprescindibles. */
    @Override
    public SensoresGrid leerSensores() throws IOException, InterruptedException {
        if (!sincronizado) {
            sincronizar();
        } else if (posicionActual.equals(objetivo) && !posicionConfirmada) {
            confirmarLlegada();
        }

        // En el destino no hay que decidir ningún movimiento: no hacen falta los bumpers
        Set<Direccion> bloqueadas =
                posicionActual.equals(objetivo)
                        ? EnumSet.noneOf(Direccion.class)
                        : obtenerBumpers();

        SensoresGrid sensores =
                new SensoresGrid(
                        posicionActual, objetivo, bloqueadas, modoEnergia, energiaRestante);
        visualizador.mostrarPercepcion(sensores);
        return sensores;
    }

    /** Copia de DBA Lab la posición y la energía oficiales. */
    private void sincronizar() throws IOException, InterruptedException {
        leerPosicion();
        leerEnergia();
        sincronizado = true;
    }

    /** Comprueba con DBA Lab que se ha llegado; si la posición no coincide, adopta la oficial. */
    private void confirmarLlegada() throws IOException, InterruptedException {
        leerPosicion();
        if (!posicionActual.equals(objetivo)) leerEnergia();
    }

    /** Bumpers de la celda actual: los recordados si ya se visitó; si no, los del sensor. */
    private Set<Direccion> obtenerBumpers() throws IOException, InterruptedException {
        Optional<Set<Direccion>> recordados = mapa.bumpersConocidos(posicionActual);
        return recordados.isPresent() ? recordados.get() : leerBumpers();
    }

    /** Envía el movimiento a DBA Lab y, si se aplica, actualiza la copia local. */
    @Override
    public void ejecutarAccion(Direccion accion) throws IOException, InterruptedException {
        // Hasta saber que el movimiento se ha aplicado, la copia local no es fiable
        sincronizado = false;
        RespuestaAccion respuesta =
                cliente.actuar(runId, tipo, "grid.move." + MOVIMIENTOS[accion.ordinal()], null);
        estadoActual = respuesta.control();
        visualizador.mostrarAccion(accion, respuesta.actionStatus(), estadoActual);
        if (!respuesta.isAplicada()) {
            throw new IllegalStateException(
                    "Movimiento rechazado: " + respuesta.motivo().orElse("sin motivo"));
        }

        posicionActual = posicionActual.mover(accion);
        posicionConfirmada = false;
        if ("FINITE".equals(modoEnergia)) energiaRestante--; // cada movimiento cuesta 1
        sincronizado = true;
    }

    /** Lee la posición oficial con el sensor grid.position. */
    private void leerPosicion() throws IOException, InterruptedException {
        LecturaSensor lectura = leer("grid.position");
        posicionActual = new Posicion(lectura.getInt("x"), lectura.getInt("y"));
        posicionConfirmada = true;
    }

    /** Lee los muros adyacentes desde grid.bumpers y los traduce a Direccion. */
    private Set<Direccion> leerBumpers() throws IOException, InterruptedException {
        LecturaSensor muros = leer("grid.bumpers");
        Set<Direccion> bloqueadas = EnumSet.noneOf(Direccion.class);
        for (Direccion d : Direccion.values()) {
            if (muros.getBoolean(MOVIMIENTOS[d.ordinal()])) bloqueadas.add(d);
        }
        return bloqueadas;
    }

    /** Lee la energía con el sensor grid.energy, si el reto lo tiene. */
    private void leerEnergia() throws IOException, InterruptedException {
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

    /** Consulta un sensor y detiene de inmediato la ejecución si el run dejó de estar activo. */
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
