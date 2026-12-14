package rescate;

import base.LecturaSensor;
import base.RespuestaAccion;

import grid.Direccion;
import grid.MapaConocido;
import grid.Posicion;
import grid.SensoresGrid;

import java.io.IOException;
import java.util.EnumSet;
import java.util.Set;

/**
 * Entorno del buscador (rol PRINCIPAL) conectado a DBA Lab. Mantiene en local la posición y la
 * energía tras cada movimiento aplicado para reducir las lecturas por paso de cuatro peticiones a
 * dos (bumpers y movimiento), confirmando siempre la posición oficial al alcanzar el destino. El
 * mapa no cambia durante el run: en una celda ya visitada reutiliza los bumpers leídos entonces y
 * el paso cuesta una sola petición.
 */
final class EntornoBuscadorDba extends EntornoBuscador {

    // Traducción de Direccion (N, E, S, O) a sufijos REST de DBA Lab
    private static final String[] MOVIMIENTOS = {"north", "east", "south", "west"};

    private final ClienteRescate cliente;
    private final int tipo;
    private final boolean tieneEnergia;

    // Estado local cacheado entre movimientos válidos del mismo run
    private Posicion posicionActual;
    private String modoEnergia = "UNLIMITED";
    private int energiaRestante = Integer.MAX_VALUE;
    private boolean sincronizado;
    private boolean posicionOficialConfirmada;

    // Bumpers ya leídos en este run, por celda
    private final MapaConocido bumpersLeidos = new MapaConocido();

    /** Constructor simplificado que asume sensor de energía disponible. */
    EntornoBuscadorDba(ClienteRescate cliente, int tipo) {
        this(cliente, tipo, true);
    }

    /** Construye el entorno del buscador indicando si el reto expone grid.energy. */
    EntornoBuscadorDba(ClienteRescate cliente, int tipo, boolean tieneEnergia) {
        super(cliente, new VistaResumen());
        this.cliente = cliente;
        this.tipo = tipo;
        this.tieneEnergia = tieneEnergia;
    }

    /** Se une al run creado por Santa, reinicia la caché local y consulta el estado oficial. */
    @Override
    public void unirse(String runId) throws IOException, InterruptedException {
        this.runId = runId;
        this.sincronizado = false;
        this.posicionOficialConfirmada = false;
        this.posicionActual = null;
        this.modoEnergia = "UNLIMITED";
        this.energiaRestante = Integer.MAX_VALUE;
        this.bumpersLeidos.olvidar();
        estadoActual = cliente.consultarEstado(runId);
        visualizador.mostrarInicio(runId, estadoActual);
    }

    /**
     * Devuelve los sensores actuales minimizando peticiones HTTP: sincronización completa al
     * inicio, solo grid.bumpers en pasos intermedios y confirmación oficial al llegar al destino.
     */
    @Override
    public SensoresGrid leerSensores() throws IOException, InterruptedException {
        Set<Direccion> bloqueadas;
        if (!sincronizado) {
            // Sincronización inicial o recuperación tras rechazo/error
            posicionActual = leerPosicion();
            bloqueadas = leerBumpers();
            actualizarEnergia();
            sincronizado = true;
            posicionOficialConfirmada = true;
        } else if (posicionActual.equals(objetivo)) {
            // Confirmar la posición oficial en DBA Lab antes de dar por alcanzada la meta
            if (!posicionOficialConfirmada) {
                posicionActual = leerPosicion();
                posicionOficialConfirmada = true;
            }
            if (posicionActual.equals(objetivo)) {
                bloqueadas = EnumSet.noneOf(Direccion.class);
            } else {
                // Si hubo desfase con la posición oficial, re-sincronizar bumpers y energía
                sincronizado = false;
                bloqueadas = leerBumpers();
                actualizarEnergia();
                sincronizado = true;
            }
        } else {
            // Paso intermedio: basta con los muros adyacentes, y si la celda ya se visitó, ni eso
            bloqueadas = bumpersLeidos.bumpersConocidos(posicionActual).orElse(null);
            if (bloqueadas == null) bloqueadas = leerBumpers();
        }

        SensoresGrid sensores =
                new SensoresGrid(
                        posicionActual, objetivo, bloqueadas, modoEnergia, energiaRestante);
        visualizador.mostrarPercepcion(sensores);
        return sensores;
    }

    /** Envía el movimiento cardinal a DBA Lab y actualiza la caché local si fue aplicado. */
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

        // Si la acción fue rechazada, invalidar la caché para re-sincronizar en la siguiente lectura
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

    /** Lee la posición oficial (x, y) desde el sensor grid.position. */
    private Posicion leerPosicion() throws IOException, InterruptedException {
        LecturaSensor pos = leer("grid.position");
        return new Posicion(pos.getInt("x"), pos.getInt("y"));
    }

    /** Lee los muros adyacentes desde grid.bumpers y los traduce a Direccion. */
    private Set<Direccion> leerBumpers() throws IOException, InterruptedException {
        LecturaSensor muros = leer("grid.bumpers");
        Set<Direccion> bloqueadas = EnumSet.noneOf(Direccion.class);
        for (Direccion d : Direccion.values()) {
            if (muros.getBoolean(MOVIMIENTOS[d.ordinal()])) bloqueadas.add(d);
        }
        bumpersLeidos.registrar(posicionActual, bloqueadas);
        return bloqueadas;
    }

    /** Actualiza el modo y saldo de energía si el reto anuncia el sensor grid.energy. */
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
