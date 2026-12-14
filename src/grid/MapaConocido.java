package grid;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Lo que el agente sabe del mapa por sus propias percepciones durante un run. Cada lectura de
 * bumpers en una celda revela sus cuatro vecinas: las bloqueadas se recuerdan como obstáculos y la
 * celda pasa a visitada. Lo que nunca se ha percibido es desconocido.
 *
 * <p>El mapa no cambia durante el run, así que lo aprendido sirve para todos los destinos de la
 * misión. Solo se guardan las celdas percibidas, no el mapa entero: en el 10.000 × 10.000 son unos
 * cientos de miles de celdas como mucho.
 */
public final class MapaConocido {

    // Estado de cada celda percibida: bit BLOQUEADA (obstáculo o fuera del mapa, según los
    // bumpers) y bit VISITADA (se leyeron sus bumpers, así que sus cuatro vecinas son conocidas)
    private static final int BLOQUEADA = 1;
    private static final int VISITADA = 2;

    private final TablaCeldas celdas = new TablaCeldas(1 << 16);
    private int visitadas;
    private int bloqueadas;

    /** Codifica una celda en un long para guardarla sin crear objetos Posicion. */
    public static long clave(int x, int y) {
        return ((long) x << 32) | (y & 0xFFFFFFFFL);
    }

    /**
     * Anota lo que perciben los bumpers desde una posición.
     *
     * @return las celdas bloqueadas que no se conocían antes de esta lectura
     */
    public List<Long> registrar(Posicion posicion, Set<Direccion> bloqueadasPercibidas) {
        if (marcar(clave(posicion.x(), posicion.y()), VISITADA)) visitadas++;
        List<Long> nuevas = new ArrayList<>(4);
        for (Direccion d : bloqueadasPercibidas) {
            long vecina = clave(posicion.x() + d.dx(), posicion.y() + d.dy());
            if (marcar(vecina, BLOQUEADA)) {
                bloqueadas++;
                nuevas.add(vecina);
            }
        }
        return nuevas;
    }

    /** Activa un bit de la celda; devuelve true si no lo tenía. */
    private boolean marcar(long celda, int bit) {
        int estado = celdas.obtener(celda, 0);
        if ((estado & bit) != 0) return false;
        celdas.poner(celda, estado | bit);
        return true;
    }

    /**
     * Las coordenadas negativas quedan fuera del mapa aunque no se hayan percibido. El límite
     * superior no se conoce hasta que lo marcan los bumpers.
     */
    public boolean bloqueada(int x, int y) {
        return x < 0 || y < 0 || (celdas.obtener(clave(x, y), 0) & BLOQUEADA) != 0;
    }

    public boolean visitada(Posicion posicion) {
        return (celdas.obtener(clave(posicion.x(), posicion.y()), 0) & VISITADA) != 0;
    }

    /**
     * Bumpers de una celda ya visitada, tal como se leyeron, sin preguntar a DBA Lab; vacío si
     * nunca se percibió.
     */
    public Optional<Set<Direccion>> bumpersConocidos(Posicion posicion) {
        if (!visitada(posicion)) return Optional.empty();
        Set<Direccion> resultado = EnumSet.noneOf(Direccion.class);
        for (Direccion d : Direccion.values()) {
            long vecina = clave(posicion.x() + d.dx(), posicion.y() + d.dy());
            if ((celdas.obtener(vecina, 0) & BLOQUEADA) != 0) resultado.add(d);
        }
        return Optional.of(resultado);
    }

    public int celdasVisitadas() {
        return visitadas;
    }

    public int celdasBloqueadas() {
        return bloqueadas;
    }

    /** Olvida todo: solo para empezar otro run. */
    public void olvidar() {
        celdas.vaciar();
        visitadas = 0;
        bloqueadas = 0;
    }
}
