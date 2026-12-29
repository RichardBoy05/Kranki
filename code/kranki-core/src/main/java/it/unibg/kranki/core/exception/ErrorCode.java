package it.unibg.kranki.core.exception;

/**
 * Enumerates typed domain and operational error codes carried by
 * {@link KrankiException} instances across the application.
 *
 * <p>
 * Constants represent pure error semantics without presentation details,
 * leaving user-facing localization to the UI layer.
 * </p>
 */
public enum ErrorCode {

    /** Deck name is null or blank. Requirements: REQ-06. */
    DECK_NAME_EMPTY,

    /**
     * A deck with the same name already exists in the workspace. Requirements:
     * REQ-06.
     */
    DECK_NAME_DUPLICATE,

    /**
     * Requested deck identifier does not exist in the workspace. Requirements:
     * REQ-06.
     */
    DECK_NOT_FOUND,

    /**
     * Exam deadline is not strictly after the current logical date. Requirements:
     * REQ-14, REQ-19.
     */
    DECK_INVALID_EXAM_DEADLINE,

    /** Flashcard front text is null or blank. Requirements: REQ-07. */
    CARD_FRONT_EMPTY,

    /**
     * Flashcard back text is null or blank for a reversed card. Requirements:
     * REQ-07, REQ-11.
     */
    REVERSED_CARD_BACK_EMPTY,

    /**
     * Requested flashcard identifier does not exist in the deck. Requirements:
     * REQ-07.
     */
    CARD_NOT_FOUND,

    /** Manually forced due date is invalid or null. Requirements: REQ-17. */
    CARD_INVALID_DUE_DATE,

    /**
     * Email address provided for authentication is null or blank. Requirements:
     * REQ-01.
     */
    AUTH_EMAIL_EMPTY,

    /** Email address format is invalid. Requirements: REQ-01. */
    AUTH_INVALID_EMAIL,

    /**
     * An account with the given email address is already registered. Requirements:
     * REQ-01.
     */
    AUTH_EMAIL_ALREADY_EXISTS,

    /**
     * Password provided for authentication is null or blank. Requirements: REQ-01.
     */
    AUTH_PASSWORD_EMPTY,

    /**
     * Password does not meet minimum strength requirements. Requirements: REQ-01.
     */
    AUTH_WEAK_PASSWORD,

    /** Provided email or password is incorrect. Requirements: REQ-01. */
    AUTH_INVALID_CREDENTIALS,

    /** The target user account has been disabled. Requirements: REQ-01. */
    AUTH_USER_DISABLED,

    /**
     * Too many failed authentication attempts were made; retry later. Requirements:
     * REQ-01.
     */
    AUTH_TOO_MANY_ATTEMPTS,

    /**
     * The current authentication session is missing or has expired. Requirements:
     * REQ-01.
     */
    AUTH_SESSION_EXPIRED,

    /**
     * Authentication failed due to an unexpected provider error. Requirements:
     * REQ-01.
     */
    AUTH_FAILED,

    /**
     * Network connection is unavailable or the remote service timed out.
     * Requirements: REQ-01, REQ-02.
     */
    NETWORK_UNAVAILABLE,

    /**
     * Remote synchronization failed due to a server or protocol error.
     * Requirements: REQ-02.
     */
    SYNC_FAILED,

    /** Failed to read persisted data from local storage. Requirements: REQ-02. */
    STORAGE_READ_FAILED,

    /** Failed to write persisted data to local storage. Requirements: REQ-02. */
    STORAGE_WRITE_FAILED,

    /**
     * Selected import file is corrupted or uses an unsupported format.
     * Requirements: REQ-04.
     */
    IMPORT_INVALID_FILE,

    /**
     * Failed to read deck data from the selected local file. Requirements: REQ-04.
     */
    IMPORT_FAILED,

    /**
     * Failed to write exported deck data to the selected local file. Requirements:
     * REQ-04.
     */
    EXPORT_FAILED,

}
