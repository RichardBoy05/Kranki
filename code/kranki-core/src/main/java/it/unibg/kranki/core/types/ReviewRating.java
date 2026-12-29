package it.unibg.kranki.core.types;

/**
 * Subjective recall quality ratings available during a study session.
 *
 * <p>
 * Requirements: REQ-13, REQ-16.
 * </p>
 */
public enum ReviewRating {
    /** Complete failure to recall; the card remains due on the same logical day. */
    AGAIN,
    /** Recalled with significant difficulty. */
    HARD,
    /** Recalled correctly with normal effort. */
    GOOD,
    /** Recalled effortlessly and immediately. */
    EASY

}
