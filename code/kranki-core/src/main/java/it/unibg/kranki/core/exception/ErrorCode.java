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

    /** Deck name is null or blank. */
    DECK_NAME_EMPTY,

    /** A deck with the same name already exists in the workspace. */
    DECK_NAME_DUPLICATE,

    /** Requested deck identifier does not exist in the workspace. */
    DECK_NOT_FOUND,

    /** Exam deadline is not strictly after the current logical date. */
    DECK_INVALID_EXAM_DEADLINE,

    /** Flashcard front text is null or blank. */
    CARD_FRONT_EMPTY,

    /** Flashcard back text is null or blank for a reversed card. */
    REVERSED_CARD_BACK_EMPTY,

    /** Requested flashcard identifier does not exist in the deck. */
    CARD_NOT_FOUND,

    /** Manually forced due date is invalid or null. */
    CARD_INVALID_DUE_DATE,

    /** Flashcard tag is null or blank. */
    CARD_TAG_EMPTY,
    
    /** Email address provided for authentication is null or blank. */
    AUTH_EMAIL_EMPTY,

    /** Email address format is invalid. */
    AUTH_INVALID_EMAIL,

    /** An account with the given email address is already registered. */
    AUTH_EMAIL_ALREADY_EXISTS,

    /** Password provided for authentication is null or blank. */
    AUTH_PASSWORD_EMPTY,

    /** Password does not meet minimum strength requirements. */
    AUTH_WEAK_PASSWORD,

    /** Provided email or password is incorrect. */
    AUTH_INVALID_CREDENTIALS,

    /** The target user account has been disabled. */
    AUTH_USER_DISABLED,

    /** Too many failed authentication attempts were made; retry later. */
    AUTH_TOO_MANY_ATTEMPTS,

    /** The current authentication session is missing or has expired. */
    AUTH_SESSION_EXPIRED,

    /** Authentication failed due to an unexpected provider error. */
    AUTH_FAILED,

    /** Network connection is unavailable or the remote service timed out. */
    NETWORK_UNAVAILABLE,

    /** Remote synchronization failed due to a server or protocol error. */
    SYNC_FAILED,

    /** Failed to read persisted data from local storage. */
    STORAGE_READ_FAILED,

    /** Failed to write persisted data to local storage. */
    STORAGE_WRITE_FAILED,

    /** Selected import file is corrupted or uses an unsupported format. */
    IMPORT_INVALID_FILE,

    /** Failed to read deck data from the selected local file. */
    IMPORT_FAILED,

    /** Failed to write exported deck data to the selected local file. */
    EXPORT_FAILED,
    
}
