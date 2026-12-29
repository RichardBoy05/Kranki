package it.unibg.kranki.core.types;

/**
 * Classifies the scheduling phase of a flashcard relative to the current
 * logical study date, independent of its lifecycle {@link CardStatus}.
 *
 * <p>
 * The four constants form a mutually exclusive partition over every flashcard:
 * unstudied cards ({@link #NEW}), cards overdue strictly before today
 * ({@link #OVERDUE}), cards scheduled exactly on today ({@link #DUE_TODAY}),
 * and cards scheduled strictly after today ({@link #SCHEDULED}).
 * </p>
 *
 * <p>
 * Requirements: REQ-08.
 * </p>
 */
public enum CardScheduleState {

    /** Card has never been studied and has no scheduled due date. */
    NEW,

    /** Card has a scheduled due date strictly before the current logical date. */
    OVERDUE,

    /** Card has a scheduled due date equal to the current logical date. */
    DUE_TODAY,

    /** Card has a scheduled due date strictly after the current logical date. */
    SCHEDULED
}
