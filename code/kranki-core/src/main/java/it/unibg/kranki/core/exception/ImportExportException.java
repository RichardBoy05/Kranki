package it.unibg.kranki.core.exception;

/**
 * Checked exception thrown when importing a deck from or exporting a deck to a
 * local exchange file fails.
 *
 * <p>
 * Requirements: REQ-04.
 * </p>
 */
public class ImportExportException extends KrankiException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates an import/export exception with an error code and technical message.
     *
     * @param errorCode typed import/export error code
     * @param message   technical English description of the failure
     */
    public ImportExportException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    /**
     * Creates an import/export exception with an error code, technical message, and
     * cause.
     *
     * @param errorCode typed import/export error code
     * @param message   technical English description of the failure
     * @param cause     underlying cause
     */
    public ImportExportException(ErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
