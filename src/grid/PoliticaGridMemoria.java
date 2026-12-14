package grid;

import base.Politica;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Navegación con memoria del mapa para la misión de rescate (práctica 3). Es la exploración por
 * fronteras del Tema 2 con el criterio combinado: coste de la ruta conocida más la distancia
 * Manhattan hasta EVA, que equivale a A* sobre el mapa de creencias.
 *
 * <p>En cada paso:
 *
 * <ol>
 *   <li>Anota en el {@link MapaConocido} lo que dicen los bumpers.
 *   <li>Si no hay plan, o un obstáculo recién descubierto lo corta, planifica de nuevo con A* desde
 *       la posición actual. Las celdas que nunca se han percibido se suponen libres (suposición de
 *       espacio libre); las bloqueadas conocidas se evitan.
 *   <li>Da el siguiente paso del plan.
 * </ol>
 *
 * <p>A diferencia de Bug0 (V2), no puede quedarse dando vueltas: cada replanificación usa todo lo
 * aprendido, así que no vuelve a intentar un camino que ya sabe cortado, y elige el lado de un muro
 * según lo que conoce de él. La memoria se conserva entre destinos: {@link #reiniciar()} solo
 * descarta el plan.
 *
 * <p>Para que replanificar sea barato en mapas de 10.000 × 10.000 se usa A* adaptativo: al
 * terminar cada búsqueda, las celdas expandidas aprenden H = f* − g, igual que LRTA* aprende H en
 * el Tema 2. La siguiente búsqueda hacia el mismo destino ya no vuelve a abrir esa zona. Sigue
 * siendo admisible porque los costes solo pueden subir (lo desconocido pasa a bloqueado, nunca al
 * revés).
 */
public class PoliticaGridMemoria implements Politica<SensoresGrid, Direccion> {

    /** El agente se detiene sin moverse para no hacer fallar el run. */
    public static final class ParadaNavegacion extends IllegalStateException {
        public ParadaNavegacion(String motivo) {
            super(motivo);
        }
    }

    private static final String MODO_ENERGIA_FINITA = "FINITE";

    // Si el buscador gasta la última unidad, el run termina antes de la entrega: debe quedar 1.
    static final int ENERGIA_MINIMA_PARA_MOVER = 2;

    // Tope de nodos por planificación. Solo se alcanza si el destino está encerrado.
    static final int MAX_EXPANSIONES = 4_000_000;

    private final MapaConocido mapa;

    // Pasos que faltan del plan actual y celdas por las que pasa, para saber si un muro lo corta
    private final ArrayDeque<Direccion> plan = new ArrayDeque<>();
    private TablaCeldas celdasPlan = new TablaCeldas();

    // H aprendida para el destino actual (A* adaptativo). Se descarta al cambiar de destino.
    private TablaCeldas hAprendida = new TablaCeldas();

    // Desde dónde debe darse el siguiente paso del plan y hacia qué destino se calculó
    private Posicion posicionEsperada;
    private Posicion destinoPlan;

    // Estadísticas para el banco de pruebas
    private int planificaciones;
    private long nodosExpandidos;

    public PoliticaGridMemoria() {
        this(new MapaConocido());
    }

    public PoliticaGridMemoria(MapaConocido mapa) {
        this.mapa = Objects.requireNonNull(mapa, "El mapa conocido no puede ser nulo");
    }

    @Override
    public Direccion aplicar(SensoresGrid sensores) {
        Objects.requireNonNull(sensores, "Los sensores de Grid no pueden ser nulos");
        Posicion pos = sensores.posicion();
        if (sensores.enObjetivo()) {
            throw new IllegalStateException("El agente ya esta en el objetivo " + pos);
        }
        // Tras moverse debe quedar al menos una unidad, o el run termina antes de la entrega.
        if (MODO_ENERGIA_FINITA.equals(sensores.modoEnergia())
                && sensores.energiaRestante() < ENERGIA_MINIMA_PARA_MOVER) {
            throw new ParadaNavegacion(
                    "Energia insuficiente en " + pos + ": quedan " + sensores.energiaRestante());
        }

        List<Long> nuevosBloqueos = mapa.registrar(pos, sensores.bloqueadas());

        if (hayQuePlanificar(sensores, nuevosBloqueos)) {
            planificar(pos, sensores.objetivo());
        }

        Direccion direccion = plan.poll();
        Posicion siguiente = pos.mover(direccion);

        // Salvaguarda: chocar contra un obstáculo o salirse del mapa cancela el run
        if (sensores.bloqueado(direccion)) {
            throw new IllegalStateException(
                    "La politica eligio " + direccion + " estando bloqueada en " + pos);
        }
        posicionEsperada = siguiente;
        return direccion;
    }

    /** Nuevo destino: descarta el plan pero conserva lo aprendido del mapa. */
    public void reiniciar() {
        plan.clear();
        celdasPlan = new TablaCeldas();
        hAprendida = new TablaCeldas();
        posicionEsperada = null;
        destinoPlan = null;
    }

    /** Otro run: olvida también el mapa. */
    public void olvidarMapa() {
        reiniciar();
        mapa.olvidar();
    }

    public MapaConocido getMapa() {
        return mapa;
    }

    public int getPlanificaciones() {
        return planificaciones;
    }

    public long getNodosExpandidos() {
        return nodosExpandidos;
    }

    public int getPasosPlanificados() {
        return plan.size();
    }

    /** El plan sirve si se calculó para este destino, desde aquí, y ningún muro nuevo lo corta. */
    private boolean hayQuePlanificar(SensoresGrid sensores, List<Long> nuevosBloqueos) {
        if (!sensores.objetivo().equals(destinoPlan)) {
            // Otro destino aunque no se haya llamado a reiniciar(): la H aprendida ya no vale
            hAprendida = new TablaCeldas();
            return true;
        }
        if (plan.isEmpty()
                || !sensores.posicion().equals(posicionEsperada)
                || sensores.bloqueado(plan.peek())) {
            return true;
        }
        // Una celda que ya se ha pisado no vuelve a estar en el resto del plan (el camino más corto
        // no repite celdas), así que basta con mirar si el muro nuevo está en el plan.
        for (long celda : nuevosBloqueos) {
            if (celdasPlan.contiene(celda)) return true;
        }
        return false;
    }

    /**
     * A* desde la posición actual hasta el destino sobre el mapa de creencias. Coste 1 por paso;
     * heurística: la H aprendida o, si no hay, la distancia Manhattan. Las dos son consistentes, así
     * que el primer camino que llega a la meta es el más corto posible con lo que se sabe. En empate
     * de f se expande antes el nodo con más g: el camino avanza en línea recta en vez de abrirse en
     * abanico.
     */
    private void planificar(Posicion origen, Posicion destino) {
        planificaciones++;
        plan.clear();
        celdasPlan = new TablaCeldas();
        destinoPlan = destino;

        long inicio = MapaConocido.clave(origen.x(), origen.y());
        long meta = MapaConocido.clave(destino.x(), destino.y());

        // Para cada nodo alcanzado: g * 4 + dirección con la que se llegó a él
        TablaCeldas alcanzados = new TablaCeldas();
        Monticulo abiertos = new Monticulo();
        // Nodos expandidos, en orden, para actualizar su H al terminar
        long[] expandidos = new long[1024];
        int numExpandidos = 0;

        alcanzados.poner(inicio, 0);
        abiertos.insertar(prioridad(heuristica(origen.x(), origen.y(), destino), 0), inicio);

        while (!abiertos.vacio()) {
            long prioridad = abiertos.prioridadMinima();
            long nodo = abiertos.extraer();
            int g = Integer.MAX_VALUE - (int) (prioridad & 0xFFFFFFFFL);
            if (g > alcanzados.obtener(nodo, 0) >> 2) continue; // entrada antigua del montículo

            if (nodo == meta) {
                nodosExpandidos += numExpandidos;
                aprenderH(expandidos, numExpandidos, alcanzados, g);
                reconstruir(alcanzados, inicio, meta);
                return;
            }
            if (numExpandidos == MAX_EXPANSIONES) break;
            if (numExpandidos == expandidos.length) {
                expandidos = Arrays.copyOf(expandidos, numExpandidos * 2);
            }
            expandidos[numExpandidos++] = nodo;

            int x = (int) (nodo >> 32);
            int y = (int) nodo;
            for (Direccion d : Direccion.values()) {
                int nx = x + d.dx();
                int ny = y + d.dy();
                if (mapa.bloqueada(nx, ny)) continue;
                long vecino = MapaConocido.clave(nx, ny);
                int ng = g + 1;
                int anterior = alcanzados.obtener(vecino, -1);
                if (anterior >= 0 && (anterior >> 2) <= ng) continue;
                alcanzados.poner(vecino, (ng << 2) | d.ordinal());
                abiertos.insertar(prioridad(ng + heuristica(nx, ny, destino), ng), vecino);
            }
        }
        nodosExpandidos += numExpandidos;
        throw new ParadaNavegacion(
                "No hay ruta conocida de " + origen + " a " + destino + " (" + numExpandidos
                        + " nodos explorados)");
    }

    /** Lo aprendido en búsquedas anteriores hacia este destino, o Manhattan si no hay nada. */
    private int heuristica(int x, int y, Posicion destino) {
        int manhattan = Math.abs(destino.x() - x) + Math.abs(destino.y() - y);
        return Math.max(manhattan, hAprendida.obtener(MapaConocido.clave(x, y), 0));
    }

    /**
     * A* adaptativo: cada nodo expandido está, como mínimo, a f* − g(n) de la meta, siendo f* el
     * coste del camino encontrado. Se guarda como su nueva H.
     */
    private void aprenderH(long[] expandidos, int cuantos, TablaCeldas alcanzados, int costeMeta) {
        for (int i = 0; i < cuantos; i++) {
            long nodo = expandidos[i];
            int g = alcanzados.obtener(nodo, 0) >> 2;
            hAprendida.poner(nodo, costeMeta - g);
        }
    }

    /** Recorre hacia atrás las direcciones guardadas para obtener el plan de inicio a meta. */
    private void reconstruir(TablaCeldas alcanzados, long inicio, long meta) {
        long nodo = meta;
        while (nodo != inicio) {
            Direccion d = Direccion.values()[alcanzados.obtener(nodo, 0) & 3];
            plan.addFirst(d);
            celdasPlan.poner(nodo, 1);
            int x = (int) (nodo >> 32) - d.dx();
            int y = (int) nodo - d.dy();
            nodo = MapaConocido.clave(x, y);
        }
    }

    /** Ordena por f ascendente y, en empate, por g descendente. */
    private static long prioridad(int f, int g) {
        return ((long) f << 32) | (Integer.MAX_VALUE - g);
    }

    /** Montículo binario de pares (prioridad, nodo) sobre arrays de long, sin crear objetos. */
    private static final class Monticulo {
        private long[] prioridades = new long[1024];
        private long[] nodos = new long[1024];
        private int tam;

        boolean vacio() {
            return tam == 0;
        }

        long prioridadMinima() {
            return prioridades[0];
        }

        void insertar(long prioridad, long nodo) {
            if (tam == prioridades.length) {
                prioridades = Arrays.copyOf(prioridades, tam * 2);
                nodos = Arrays.copyOf(nodos, tam * 2);
            }
            int i = tam++;
            while (i > 0) {
                int padre = (i - 1) / 2;
                if (prioridades[padre] <= prioridad) break;
                prioridades[i] = prioridades[padre];
                nodos[i] = nodos[padre];
                i = padre;
            }
            prioridades[i] = prioridad;
            nodos[i] = nodo;
        }

        long extraer() {
            long resultado = nodos[0];
            tam--;
            long prioridad = prioridades[tam];
            long nodo = nodos[tam];
            int i = 0;
            while (true) {
                int hijo = 2 * i + 1;
                if (hijo >= tam) break;
                if (hijo + 1 < tam && prioridades[hijo + 1] < prioridades[hijo]) hijo++;
                if (prioridades[hijo] >= prioridad) break;
                prioridades[i] = prioridades[hijo];
                nodos[i] = nodos[hijo];
                i = hijo;
            }
            prioridades[i] = prioridad;
            nodos[i] = nodo;
            return resultado;
        }
    }
}
