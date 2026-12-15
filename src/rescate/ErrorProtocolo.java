package rescate;

/** La conversación no puede continuar: mensaje inesperado, mal formado o que no ha llegado. */
public class ErrorProtocolo extends Exception {
    public ErrorProtocolo(String motivo) {
        super(motivo);
    }
}
