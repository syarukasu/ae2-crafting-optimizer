package cn.dancingsnow.neoecoae.api.me.provider;

/** A batch of which nobody knows whether it was taken. Compile-only signature of NeoECOAE 20.5.12. Never bundled. */
public final class ECOIndeterminateBatchException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public ECOIndeterminateBatchException(String message, Throwable cause) {
        super(message, cause);
    }
}
