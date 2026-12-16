package rescate;

import java.util.Optional;

/**
 * Los tres formatos de la práctica. Un texto se reconoce por sus expresiones de inicio y fin; el
 * cuerpo nunca se modifica. No depende de JADE.
 */
public enum Idioma {
    GENERACION_Z("Bro ", " En Plan"),
    PARA_SANTA("Rakas Joulupukki ", " Kiitos"),
    DE_SANTA("Hyvää joulua ", " Nähdään pian");

    private final String inicio;
    private final String fin;

    Idioma(String inicio, String fin) {
        this.inicio = inicio;
        this.fin = fin;
    }

    /** Añade las expresiones de inicio y fin de este idioma a un cuerpo. */
    public String envolver(String cuerpo) {
        return inicio + cuerpo + fin;
    }

    /** Cuerpo del texto si está en este idioma; vacío si no lo está o no hay cuerpo. */
    public Optional<String> cuerpo(String texto) {
        if (texto == null
                || !texto.startsWith(inicio)
                || !texto.endsWith(fin)
                || texto.length() <= inicio.length() + fin.length()) {
            return Optional.empty();
        }
        return Optional.of(texto.substring(inicio.length(), texto.length() - fin.length()));
    }

    /** Lo que hace el elfo: generación Z a finlandés para Santa, y finlandés de Santa a gen Z. */
    public static Optional<String> traducir(String texto) {
        return GENERACION_Z
                .cuerpo(texto)
                .map(PARA_SANTA::envolver)
                .or(() -> DE_SANTA.cuerpo(texto).map(GENERACION_Z::envolver));
    }
}
