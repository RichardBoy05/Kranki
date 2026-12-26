package it.unibg.kranki.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.types.AppLanguage;

/**
 * Unit tests for {@link UserPreferences} defaults, immutability, and logical
 * rollover date calculations.
 *
 * <p>
 * Requirements: REQ-20.
 * </p>
 */
class UserPreferencesTest {

    private static final ZoneId ROME_ZONE = ZoneId.of("Europe/Rome");

    /**
     * Verifies that the default constructor applies the documented default
     * preferences.
     *
     * <p>
     * Requirements: REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-20: Default constructor initializes 04:00 rollover, IT language, and auto-bury disabled")
    void defaultConstructorInitializesExpectedDefaults() {
        UserPreferences defaults = new UserPreferences();

        assertEquals(UserPreferences.DEFAULT_ROLLOVER_TIME, defaults.getRolloverTime());
        assertEquals(UserPreferences.DEFAULT_LANGUAGE, defaults.getLanguage());
        assertFalse(defaults.isAutoBuryNewCards());
    }

    /**
     * Verifies that rollover times are normalized to minute precision and
     * {@code null} required fields are rejected.
     *
     * <p>
     * Requirements: REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-20: Constructor truncates rollover seconds and rejects null arguments")
    void constructorTruncatesSecondsAndRejectsNullArguments() {
        UserPreferences prefs = new UserPreferences(LocalTime.of(5, 30, 45, 999), AppLanguage.EN, true);

        assertEquals(LocalTime.of(5, 30), prefs.getRolloverTime());
        assertEquals(AppLanguage.EN, prefs.getLanguage());
        assertTrue(prefs.isAutoBuryNewCards());

        LocalTime fourAm = LocalTime.of(4, 0);
        assertThrows(NullPointerException.class, () -> new UserPreferences(null, AppLanguage.IT, false));
        assertThrows(NullPointerException.class, () -> new UserPreferences(fourAm, null, false));
    }

    /**
     * Verifies that {@code with*} methods produce updated immutable copies without
     * mutating the original instance.
     *
     * <p>
     * Requirements: REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-20: with-methods produce updated immutable copies and validate inputs")
    void withMethodsReturnUpdatedCopiesWithoutMutatingOriginal() {
        UserPreferences original = new UserPreferences();

        UserPreferences updatedTime = original.withRolloverTime(LocalTime.of(2, 15, 50));
        UserPreferences updatedLang = updatedTime.withLanguage(AppLanguage.EN);
        UserPreferences updatedBury = updatedLang.withAutoBuryNewCards(true);

        assertEquals(LocalTime.of(4, 0), original.getRolloverTime());
        assertEquals(AppLanguage.IT, original.getLanguage());
        assertFalse(original.isAutoBuryNewCards());

        assertEquals(LocalTime.of(2, 15), updatedBury.getRolloverTime());
        assertEquals(AppLanguage.EN, updatedBury.getLanguage());
        assertTrue(updatedBury.isAutoBuryNewCards());

        assertThrows(NullPointerException.class, () -> original.withRolloverTime(null));
        assertThrows(NullPointerException.class, () -> original.withLanguage(null));
    }

    /**
     * Verifies logical study date resolution strictly before, exactly at, and after
     * the configured rollover time.
     *
     * <p>
     * Requirements: REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-20: computeLogicalDate shifts to previous day strictly before rollover time")
    void computeLogicalDateHandlesBeforeAtAndAfterRollover() {
        UserPreferences prefs = new UserPreferences(LocalTime.of(4, 0), AppLanguage.IT, false);

        ZonedDateTime beforeRollover = ZonedDateTime.of(2026, 10, 15, 3, 59, 59, 0, ROME_ZONE);
        ZonedDateTime atRollover = ZonedDateTime.of(2026, 10, 15, 4, 0, 0, 0, ROME_ZONE);
        ZonedDateTime afterRollover = ZonedDateTime.of(2026, 10, 15, 23, 30, 0, 0, ROME_ZONE);

        assertEquals(LocalDate.of(2026, 10, 14), prefs.computeLogicalDate(beforeRollover));
        assertEquals(LocalDate.of(2026, 10, 15), prefs.computeLogicalDate(atRollover));
        assertEquals(LocalDate.of(2026, 10, 15), prefs.computeLogicalDate(afterRollover));

        UserPreferences midnightRollover = prefs.withRolloverTime(LocalTime.MIDNIGHT);
        ZonedDateTime midnight = ZonedDateTime.of(2026, 10, 15, 0, 0, 0, 0, ROME_ZONE);
        assertEquals(LocalDate.of(2026, 10, 15), midnightRollover.computeLogicalDate(midnight));

        assertThrows(NullPointerException.class, () -> prefs.computeLogicalDate(null));
    }

    /**
     * Verifies value-based equality and hash code consistency across all fields.
     */
    @Test
    void equalsAndHashCodeCompareAllPreferenceFields() {
        UserPreferences first = new UserPreferences(LocalTime.of(3, 30), AppLanguage.EN, true);
        UserPreferences sameReference = first;
        UserPreferences equal = new UserPreferences(LocalTime.of(3, 30, 59), AppLanguage.EN, true);
        UserPreferences different = new UserPreferences(LocalTime.of(3, 30), AppLanguage.IT, true);
        Object differentType = "not-preferences";

        assertEquals(first, sameReference);
        assertEquals(first, equal);
        assertEquals(first.hashCode(), equal.hashCode());
        assertNotEquals(first, different);
        assertNotEquals(first, differentType);
    }
}