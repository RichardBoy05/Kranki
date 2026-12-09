package it.unibg.kranki.core.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import it.unibg.kranki.core.types.AppLanguage;

/**
 * Immutable value object holding global user preferences (logical-day rollover
 * time, UI language, and automatic burying of newly created cards) and
 * computing the logical study date.
 */
public final class UserPreferences {

    /** Default logical-day rollover time (04:00). */
    public static final LocalTime DEFAULT_ROLLOVER_TIME = LocalTime.of(4, 0);

    /** Default UI language. */
    public static final AppLanguage DEFAULT_LANGUAGE = AppLanguage.IT;

    /** Default setting for automatically burying newly created cards. */
    public static final boolean DEFAULT_AUTO_BURY_NEW_CARDS = false;

    private final LocalTime rolloverTime;
    private final AppLanguage language;
    private final boolean autoBuryNewCards;

    /**
     * Creates user preferences initialized with default values ({@code 04:00}
     * rollover time, {@link AppLanguage#IT}, and {@code autoBuryNewCards = false}).
     */
    public UserPreferences() {
        this(DEFAULT_ROLLOVER_TIME, DEFAULT_LANGUAGE, DEFAULT_AUTO_BURY_NEW_CARDS);
    }

    /**
     * Creates validated user preferences with the specified settings. The rollover
     * time is normalized to minute precision by truncating seconds and nanoseconds.
     *
     * @param rolloverTime     logical-day rollover time (must not be {@code null})
     * @param language         selected application language (must not be
     *                         {@code null})
     * @param autoBuryNewCards whether newly created cards should be buried
     *                         automatically
     */
    public UserPreferences(LocalTime rolloverTime, AppLanguage language, boolean autoBuryNewCards) {
        this.rolloverTime = Objects.requireNonNull(rolloverTime, "rolloverTime must not be null")
                .truncatedTo(ChronoUnit.MINUTES);
        this.language = Objects.requireNonNull(language, "language must not be null");
        this.autoBuryNewCards = autoBuryNewCards;
    }

    /**
     * Returns the logical-day rollover time at minute precision.
     *
     * @return rollover {@link LocalTime}
     */
    public LocalTime getRolloverTime() {
        return rolloverTime;
    }

    /**
     * Returns the configured application language.
     *
     * @return selected {@link AppLanguage}
     */
    public AppLanguage getLanguage() {
        return language;
    }

    /**
     * Returns whether newly created flashcards should be automatically buried for
     * the current logical day.
     *
     * @return {@code true} if auto-bury is enabled, {@code false} otherwise
     */
    public boolean isAutoBuryNewCards() {
        return autoBuryNewCards;
    }

    /**
     * Returns a copy of these preferences with an updated rollover time.
     *
     * @param newRolloverTime new logical-day rollover time (must not be
     *                        {@code null})
     * @return a new {@link UserPreferences} instance
     */
    public UserPreferences withRolloverTime(LocalTime newRolloverTime) {
        return new UserPreferences(newRolloverTime, language, autoBuryNewCards);
    }

    /**
     * Returns a copy of these preferences with an updated application language.
     *
     * @param newLanguage new language (must not be {@code null})
     * @return a new {@link UserPreferences} instance
     */
    public UserPreferences withLanguage(AppLanguage newLanguage) {
        return new UserPreferences(rolloverTime, newLanguage, autoBuryNewCards);
    }

    /**
     * Returns a copy of these preferences with an updated auto-bury flag.
     *
     * @param newAutoBuryNewCards whether newly created cards are automatically
     *                            buried
     * @return a new {@link UserPreferences} instance
     */
    public UserPreferences withAutoBuryNewCards(boolean newAutoBuryNewCards) {
        return new UserPreferences(rolloverTime, language, newAutoBuryNewCards);
    }

    /**
     * Computes the logical study date for the given zoned moment based on
     * wall-clock local time. Times strictly before {@code rolloverTime} belong to
     * the previous calendar day.
     *
     * <p>
     * Note: if {@code rolloverTime} is configured inside a DST fall-back window
     * (typically 01:00-03:00), repeated local wall-clock times may temporarily move
     * the computed logical date backward by one day.
     * </p>
     *
     * @param moment zoned date-time to evaluate (must not be {@code null})
     * @return the logical {@link LocalDate}
     */
    public LocalDate computeLogicalDate(ZonedDateTime moment) {
        Objects.requireNonNull(moment, "moment must not be null");
        return moment.toLocalTime().isBefore(rolloverTime) ? moment.toLocalDate().minusDays(1) : moment.toLocalDate();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof UserPreferences other)) {
            return false;
        }
        return autoBuryNewCards == other.autoBuryNewCards && Objects.equals(rolloverTime, other.rolloverTime)
                && language == other.language;
    }

    @Override
    public String toString() {
        return "UserPreferences[rolloverTime=" + rolloverTime + ", language=" + language + ", autoBuryNewCards="
                + autoBuryNewCards + "]";
    }

    @Override
    public int hashCode() {
        return Objects.hash(rolloverTime, language, autoBuryNewCards);
    }
}