package it.unibg.kranki.core.exception;

/**
 * Checked exception thrown when remote cloud synchronization or public catalog
 * communication fails.
 */
public class SyncException extends KrankiException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates a synchronization exception with an error code and technical message.
     *
     * @param errorCode typed synchronization error code
     * @param message   technical English description of the failure
     */
    public SyncException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    /**
     * Creates a synchronization exception with an error code, technical message,
     * and cause.
     *
     * @param errorCode typed synchronization error code
     * @param message   technical English description of the failure
     * @param cause     underlying cause
     */
    public SyncException(ErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
