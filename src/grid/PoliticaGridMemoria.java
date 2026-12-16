package grid;

import base.Politica;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Navegación con memoria del mapa para la misión de rescate (práctica 3).
 *
 * <p>La idea: planificar la ruta más corta con lo que se sabe, suponer libre lo que no se ha visto y
 * corregir el plan cuando aparece un muro. En cada paso:
 *
 * <ol>
 *   <li>Anota en el {@link MapaConocido} los muros que indican los bumpers.
 *   <li>Si no hay plan, o un muro lo corta, calcula otro con A* desde la posición actual.
 *   <li>Da el siguiente paso del plan.
 * </ol>
 *
 * <p>No se queda dando vueltas, como le pasaba a {@link PoliticaGridV2} (Bug0) en el mapa de 10.000
 * × 10.000: cada plan evita todos los muros conocidos, así que nunca repite un camino que ya sabe
 * cortado.
 *
 * <p>Corresponde a la exploración por fronteras del Tema 2 con criterio combinado: coste de la ruta
 * conocida más distancia Manhattan al objetivo. La heurística se mejora tras cada búsqueda, como en
 * LRTA*; ver {@link #aprenderHeuristica}.
 */
public class PoliticaGridMemoria implements Politica<SensoresGrid, Direccion> {

    /** El agente se detiene sin moverse para no hacer fallar el run. */
    public static final class ParadaNavegacion extends IllegalStateException {
        public ParadaNavegacion(String motivo) {
            super(motivo);
        }
    }

    /**
     * Celda alcanzada durante una búsqueda A*.
     *
     * @param celda posición alcanzada
     * @param coste pasos desde el origen; es la g de A*
     * @param total coste más la heurística hasta el destino; es la f de A*
     * @param anterior nodo desde el que se llegó; null en el origen
     * @param movimiento dirección con la que se llegó; null en el origen
     */
    private record Nodo(
            Posicion celda, int coste, int total, Nodo anterior, Direccion movimiento) {}

    /**
     * Orden en que A* explora: primero el menor total y, en empate, el nodo más avanzado. Así el
     * camino progresa en línea recta en vez de abrirse en abanico.
     */
    private static final Comparator<Nodo> MAS_PROMETEDOR =
            Comparator.comparingInt(Nodo::total)
                    .thenComparing(Comparator.comparingInt(Nodo::coste).reversed());

    private static final String MODO_ENERGIA_FINITA = "FINITE";

    // Si el buscador gasta la última unidad, el run termina antes de la entrega: debe quedar 1.
    static final int ENERGIA_MINIMA_PARA_MOVER = 2;

    // Tope de celdas por búsqueda. Solo se alcanza si el destino está encerrado.
    static final int MAX_EXPLORADAS = 4_000_000;

    // Lo aprendido del mapa. Se conserva al cambiar de destino.
    private final MapaConocido mapa;

    // Plan actual: movimientos que faltan y celdas por las que pasa
    private final ArrayDeque<Direccion> plan = new ArrayDeque<>();
    private final Set<Posicion> celdasPlan = new HashSet<>();

    // Destino del plan y celda desde la que toca dar el siguiente paso
    private Posicion destino;
    private Posicion posicionEsperada;

    // Distancia mínima al destino aprendida en búsquedas anteriores. Solo vale para ese destino.
    private final Map<Posicion, Integer> heuristicaAprendida = new HashMap<>();

    /** Política con un mapa propio, para usarla por separado. */
    public PoliticaGridMemoria() {
        this(new MapaConocido());
    }

    /** Política que anota lo percibido en un mapa compartido con el entorno. */
    public PoliticaGridMemoria(MapaConocido mapa) {
        this.mapa = Objects.requireNonNull(mapa, "El mapa conocido no puede ser nulo");
    }

    /** Decide el siguiente movimiento hacia el objetivo que indican los sensores. */
    @Override
    public Direccion aplicar(SensoresGrid sensores) {
        Objects.requireNonNull(sensores, "Los sensores de Grid no pueden ser nulos");
        Posicion posicion = sensores.posicion();
        comprobarQuePuedeMoverse(sensores);

        // 1. Recordar los muros percibidos
        mapa.registrar(posicion, sensores.bloqueadas());

        // 2. Planificar solo si el plan actual no sirve
        if (!sensores.objetivo().equals(destino)) {
            reiniciar();
            destino = sensores.objetivo();
        }
        if (!planValido(sensores)) {
            planificar(posicion);
        }

        // 3. Dar el siguiente paso del plan
        Direccion direccion = plan.poll();
        if (sensores.bloqueado(direccion)) {
            // No debería ocurrir: chocar cancela el run, así que se comprueba siempre
            throw new IllegalStateException(
                    "La politica eligio " + direccion + " estando bloqueada en " + posicion);
        }
        posicionEsperada = posicion.mover(direccion);
        return direccion;
    }

    /** Descarta el plan y la heurística aprendida, que dependen del destino. Conserva el mapa. */
    public void reiniciar() {
        plan.clear();
        celdasPlan.clear();
        heuristicaAprendida.clear();
        destino = null;
        posicionEsperada = null;
    }

    /** Detiene la navegación si ya se ha llegado o si moverse agotaría la energía. */
    private void comprobarQuePuedeMoverse(SensoresGrid sensores) {
        if (sensores.enObjetivo()) {
            throw new IllegalStateException(
                    "El agente ya esta en el objetivo " + sensores.posicion());
        }
        if (MODO_ENERGIA_FINITA.equals(sensores.modoEnergia())
                && sensores.energiaRestante() < ENERGIA_MINIMA_PARA_MOVER) {
            throw new ParadaNavegacion(
                    "Energia insuficiente en "
                            + sensores.posicion()
                            + ": quedan "
                            + sensores.energiaRestante());
        }
    }

    /** El plan sirve si quedan pasos, se está donde se esperaba y ningún muro percibido lo corta. */
    private boolean planValido(SensoresGrid sensores) {
        Posicion posicion = sensores.posicion();
        if (plan.isEmpty() || !posicion.equals(posicionEsperada)) {
            return false;
        }
        for (Direccion direccion : sensores.bloqueadas()) {
            if (celdasPlan.contains(posicion.mover(direccion))) return false;
        }
        return true;
    }

    /** Sustituye el plan por la ruta más corta hasta el destino según el mapa conocido. */
    private void planificar(Posicion origen) {
        List<Nodo> explorados = new ArrayList<>();
        Nodo meta = buscarRuta(origen, explorados);
        if (meta == null) {
            throw new ParadaNavegacion(
                    "No hay ruta conocida de "
                            + origen
                            + " a "
                            + destino
                            + " ("
                            + explorados.size()
                            + " celdas exploradas)");
        }
        aprenderHeuristica(explorados, meta.coste());
        guardarPlan(meta);
    }

    /**
     * A* desde el origen hasta el destino. Cada paso cuesta 1 y las celdas desconocidas se suponen
     * libres. Como la heurística nunca supera la distancia real, la primera ruta que llega al
     * destino es la más corta.
     *
     * @param explorados lista en la que se anotan los nodos explorados
     * @return el nodo del destino, enlazado con toda la ruta, o null si no se puede llegar
     */
    private Nodo buscarRuta(Posicion origen, List<Nodo> explorados) {
        // Mejor nodo encontrado para cada celda, y nodos pendientes de explorar
        Map<Posicion, Nodo> mejores = new HashMap<>();
        PriorityQueue<Nodo> pendientes = new PriorityQueue<>(MAS_PROMETEDOR);

        Nodo inicio = new Nodo(origen, 0, heuristica(origen), null, null);
        mejores.put(origen, inicio);
        pendientes.add(inicio);

        while (!pendientes.isEmpty() && explorados.size() < MAX_EXPLORADAS) {
            Nodo actual = pendientes.poll();
            if (actual.celda().equals(destino)) return actual;

            // Después de añadirlo se encontró un camino mejor a esta celda: se ignora
            if (mejores.get(actual.celda()) != actual) continue;

            explorados.add(actual);
            explorarVecinas(actual, mejores, pendientes);
        }
        return null;
    }

    /** Añade a pendientes las celdas vecinas a las que se llega por un camino mejor. */
    private void explorarVecinas(
            Nodo actual, Map<Posicion, Nodo> mejores, PriorityQueue<Nodo> pendientes) {
        int coste = actual.coste() + 1;
        for (Direccion direccion : Direccion.values()) {
            Posicion vecina = actual.celda().mover(direccion);
            if (mapa.bloqueada(vecina)) continue;

            Nodo conocido = mejores.get(vecina);
            if (conocido != null && conocido.coste() <= coste) continue;

            Nodo nuevo =
                    new Nodo(vecina, coste, coste + heuristica(vecina), actual, direccion);
            mejores.put(vecina, nuevo);
            pendientes.add(nuevo);
        }
    }

    /** Pasos que faltan como mínimo: lo aprendido para esa celda o, si es mayor, Manhattan. */
    private int heuristica(Posicion celda) {
        return Math.max(
                celda.distanciaManhattan(destino), heuristicaAprendida.getOrDefault(celda, 0));
    }

    /**
     * Mejora la heurística con el resultado de la búsqueda (A* adaptativo). Si la ruta completa
     * cuesta C y una celda explorada está a g pasos del origen, desde ella faltan al menos C − g: si
     * faltaran menos, la ruta por esa celda sería más corta que C.
     *
     * <p>Con estos valores la siguiente búsqueda no vuelve a recorrer la misma zona. Siguen siendo
     * válidos al descubrir muros, porque un muro nuevo solo puede alargar las rutas.
     */
    private void aprenderHeuristica(List<Nodo> explorados, int costeRuta) {
        for (Nodo nodo : explorados) {
            heuristicaAprendida.put(nodo.celda(), costeRuta - nodo.coste());
        }
    }

    /** Recorre la ruta desde el destino hacia atrás para obtener los movimientos en orden. */
    private void guardarPlan(Nodo meta) {
        plan.clear();
        celdasPlan.clear();
        for (Nodo nodo = meta; nodo.anterior() != null; nodo = nodo.anterior()) {
            plan.addFirst(nodo.movimiento());
            celdasPlan.add(nodo.celda());
        }
    }
}
