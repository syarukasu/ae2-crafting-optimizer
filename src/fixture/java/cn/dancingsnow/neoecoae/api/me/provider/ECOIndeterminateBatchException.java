package cn.dancingsnow.neoecoae.api.me.provider;

/** A batch of which nobody knows whether it was taken. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public final class ECOIndeterminateBatchException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public ECOIndeterminateBatchException(String message, Throwable cause) {
        super(message, cause);
    }
}
