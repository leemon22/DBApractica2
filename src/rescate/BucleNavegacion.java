package rescate;

import base.BucleAgentico;
import base.Politica;

import grid.Direccion;
import grid.SensoresGrid;

import jade.core.Agent;

/** Bucle agéntico de un solo tramo: lleva al buscador hasta un destino y avisa al protocolo. */
final class BucleNavegacion extends BucleAgentico<SensoresGrid, Direccion> {

    private final Runnable alTerminar;
    private boolean haLlegado;
    private String fallo = "El run ya no está activo";

    BucleNavegacion(
            Agent agente,
            EntornoBuscador entorno,
            Politica<SensoresGrid, Direccion> politica,
            Runnable alTerminar) {
        super(agente, entorno, politica);
        this.alTerminar = alTerminar;
    }

    /** La posición recién leída es la oficial: por eso la llegada se decide aquí. */
    @Override
    protected boolean debeActuar(SensoresGrid sensores) throws Exception {
        boolean activo = super.debeActuar(sensores);
        haLlegado = activo && sensores.enObjetivo();
        return activo && !haLlegado;
    }

    @Override
    protected void manejarError(Exception e) {
        fallo = String.valueOf(e.getMessage());
        System.err.println("Navegación detenida: " + fallo);
    }

    boolean haLlegado() {
        return haLlegado;
    }

    String fallo() {
        return fallo;
    }

    /** No borra el agente: todavía quedan destinos o la entrega. */
    @Override
    public int onEnd() {
        alTerminar.run();
        return 0;
    }
}
