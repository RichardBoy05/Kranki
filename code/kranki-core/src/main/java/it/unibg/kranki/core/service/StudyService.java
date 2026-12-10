package it.unibg.kranki.core.service;

import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.GamificationSummary;
import it.unibg.kranki.core.dto.MilestoneProgress;
import it.unibg.kranki.core.exception.ValidationException;

/**
 * Application service facade managing spaced-repetition study sessions, study
 * statistics, streaks, and milestone progression.
 */
public class StudyService {

    private static final Logger LOG = LogManager.getLogger(StudyService.class);

    /**
     * Creates a study service.
     */
    public StudyService() {
        // Default constructor for initial temporary wiring
    }

    /**
     * Returns the current user's streak and milestone progression summary for the
     * main workspace dashboard.
     *
     * @return immutable {@link GamificationSummary}
     */
    public GamificationSummary getGamificationSummary() {
        MilestoneProgress volume = new MilestoneProgress(3, 3500, 2000, 5000);
        MilestoneProgress streak = new MilestoneProgress(5, 410, 365, 365);
        return new GamificationSummary(12, 410, false, volume, streak);
    }

    /**
     * Starts an active study session for the specified deck.
     *
     * @param deckId identifier of the active deck to study
     * @throws ValidationException   if the deck identifier does not exist
     * @throws IllegalStateException if the deck is archived or has no studyable
     *                               cards available today
     */
    public void startSession(String deckId) throws ValidationException {
        Objects.requireNonNull(deckId, "Deck id must not be null");
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
        LOG.info("Started temporary test study session for deck {}", deckId);
    }
}
