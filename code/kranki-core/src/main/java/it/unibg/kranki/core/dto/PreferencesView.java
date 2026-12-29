package it.unibg.kranki.core.dto;

import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import it.unibg.kranki.core.types.AppLanguage;

/**
 * Immutable projection of global user preferences exposed to the settings view
 * and application bootstrap.
 *
 * <p>
 * Requirements: REQ-20.
 * </p>
 *
 * @param language         selected application language (must not be
 *                         {@code null})
 * @param rolloverTime     logical-day rollover time normalized to minute
 *                         precision (must not be {@code null})
 * @param autoBuryNewCards whether newly created flashcards are automatically
 *                         buried for the current logical day
 */
public record PreferencesView(AppLanguage language, LocalTime rolloverTime, boolean autoBuryNewCards) {

    /**
     * Validates and normalizes user preferences invariants upon construction.
     */
    public PreferencesView {
        Objects.requireNonNull(language, "Language must not be null");
        Objects.requireNonNull(rolloverTime, "Rollover time must not be null");
        rolloverTime = rolloverTime.truncatedTo(ChronoUnit.MINUTES);
    }
}
