package it.unibg.kranki.core.types;

/**
 * Lifecycle visibility state of a flashcard with respect to study sessions.
 *
 * <p>
 * Requirements: REQ-08, REQ-16, REQ-17.
 * </p>
 */
public enum CardStatus {
    /** Card is active and eligible for scheduling and study. */
    ACTIVE,
    /** Card is indefinitely excluded from study until manually reactivated. */
    SUSPENDED,
    /** Card is temporarily excluded from study for the current logical day. */
    BURIED
}
