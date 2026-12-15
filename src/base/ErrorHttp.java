package base;

/** DBA Lab ha respondido con un código distinto de 2xx. */
public class ErrorHttp extends IllegalStateException {

    private final int estado;

    public ErrorHttp(int estado, String mensaje) {
        super(mensaje);
        this.estado = estado;
    }

    public int estado() {
        return estado;
    }
}
