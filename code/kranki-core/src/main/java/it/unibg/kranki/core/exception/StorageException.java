package it.unibg.kranki.core.exception;

/**
 * Checked exception thrown when reading from or writing to local persistent
 * storage fails.
 *
 * <p>
 * Requirements: REQ-02.
 * </p>
 */
public class StorageException extends KrankiException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates a storage exception with an error code and technical message.
     *
     * @param errorCode typed storage error code
     * @param message   technical English description of the failure
     */
    public StorageException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    /**
     * Creates a storage exception with an error code, technical message, and cause.
     *
     * @param errorCode typed storage error code
     * @param message   technical English description of the failure
     * @param cause     underlying cause
     */
    public StorageException(ErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
