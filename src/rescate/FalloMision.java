package rescate;

/** DBA Lab ha rechazado una operación de la misión. El mensaje es el reasonCode oficial. */
public class FalloMision extends Exception {
    public FalloMision(String reasonCode) {
        super(reasonCode);
    }
}
