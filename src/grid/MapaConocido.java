package grid;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Memoria del mapa: lo que el agente ha percibido con los bumpers durante el run. Una celda que no
 * aparece aquí es desconocida.
 *
 * <p>El mapa no cambia durante el run, así que lo aprendido en un tramo sirve para los siguientes.
 * Solo se guardan las celdas percibidas, nunca el mapa entero.
 */
public final class MapaConocido {

    // Celdas en las que ha estado el agente, con los bumpers que leyó en cada una
    private final Map<Posicion, Set<Direccion>> bumpersLeidos = new HashMap<>();

    // Celdas que se sabe que no se pueden pisar: obstáculos o fuera del mapa
    private final Set<Posicion> bloqueadas = new HashSet<>();

    /** Anota los bumpers leídos en una celda y marca como bloqueadas las vecinas que indican. */
    public void registrar(Posicion posicion, Set<Direccion> bumpers) {
        bumpersLeidos.put(posicion, bumpers);
        for (Direccion direccion : bumpers) {
            bloqueadas.add(posicion.mover(direccion));
        }
    }

    /**
     * Indica si se sabe que una celda no se puede pisar. Las coordenadas negativas siempre están
     * fuera del mapa; el límite contrario no se conoce hasta que lo marcan los bumpers.
     */
    public boolean bloqueada(Posicion celda) {
        return celda.x() < 0 || celda.y() < 0 || bloqueadas.contains(celda);
    }

    /** Bumpers que se leyeron en una celda; vacío si el agente nunca ha estado en ella. */
    public Optional<Set<Direccion>> bumpersConocidos(Posicion celda) {
        return Optional.ofNullable(bumpersLeidos.get(celda));
    }

    /** Olvida todo. Solo para empezar otro run, que puede tener otro mapa. */
    public void olvidar() {
        bumpersLeidos.clear();
        bloqueadas.clear();
    }
}
