package rescate;

import grid.Posicion;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Destino que Rudolph comunica al buscador: un reno o la cabaña. */
public record Objetivo(Tipo tipo, int id, Posicion posicion) {

    /** Los nombres coinciden con el campo kind del sensor grid.rescue.objective. */
    public enum Tipo {
        REINDEER,
        CABIN
    }

    private static final Pattern FORMATO =
            Pattern.compile("kind=(REINDEER|CABIN) id=(\\d+) x=(\\d+) y=(\\d+)");

    public Objetivo {
        Objects.requireNonNull(tipo, "El tipo no puede ser nulo");
        Objects.requireNonNull(posicion, "La posición no puede ser nula");
    }

    /** Contenido del mensaje ACL, por ejemplo "kind=REINDEER id=1 x=4 y=7". */
    public String aContenido() {
        return "kind=" + tipo + " id=" + id + " x=" + posicion.x() + " y=" + posicion.y();
    }

    /** Interpreta el contenido de un mensaje de Rudolph; es la inversa de aContenido. */
    public static Objetivo deContenido(String contenido) throws ErrorProtocolo {
        Matcher m = FORMATO.matcher(contenido == null ? "" : contenido);
        if (!m.matches()) throw new ErrorProtocolo("Destino con formato incorrecto: " + contenido);
        return new Objetivo(
                Tipo.valueOf(m.group(1)),
                Integer.parseInt(m.group(2)),
                new Posicion(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4))));
    }
}
