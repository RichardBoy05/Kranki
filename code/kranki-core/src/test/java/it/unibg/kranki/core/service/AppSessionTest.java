package it.unibg.kranki.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Unit tests verifying lifecycle invariants, reference-identity checks, and
 * dirty-flag isolation for {@link AppSession}.
 */
class AppSessionTest {

    private AppSession appSession;

    @BeforeEach
    void setUp() {
        appSession = new AppSession();
    }

    /**
     * Ensures a newly created session starts closed, exposes no user email, keeps
     * the preferences dirty flag false, and rejects access to active state.
     */
    @Test
    void closedSessionRejectsAccessAndReportsUnauthenticated() {
        assertFalse(appSession.isAuthenticated());
        assertTrue(appSession.getCurrentUserEmail().isEmpty());
        assertFalse(appSession.hasUnsyncedPreferences());

        assertThrows(IllegalStateException.class, appSession::requireWorkspace);
        assertThrows(IllegalStateException.class, appSession::requireStudyStats);
        assertThrows(IllegalStateException.class, appSession::markPreferencesDirty);
    }

    /**
     * Verifies that opening a session strips email whitespace, stores the exact
     * workspace and statistics instances, resets any prior preferences dirty flag,
     * and initializes empty statistics when using the two-argument overload.
     */
    @Test
    void openInitializesStateNormalizesEmailAndResetsDirtyFlag() {
        Workspace firstWorkspace = new Workspace();
        StudyStats firstStats = StudyStats.empty();
        firstStats.recordReview(LocalDate.of(2026, 10, 15), ReviewRating.GOOD, 1_500L, true);

        appSession.open("  user@unibg.it  ", firstWorkspace, firstStats);
        appSession.markPreferencesDirty();

        assertTrue(appSession.isAuthenticated());
        assertEquals("user@unibg.it", appSession.getCurrentUserEmail().orElseThrow());
        assertSame(firstWorkspace, appSession.requireWorkspace());
        assertSame(firstStats, appSession.requireStudyStats());
        assertTrue(appSession.hasUnsyncedPreferences());

        // Re-opening must isolate the next user from the previous dirty flag and stats.
        Workspace secondWorkspace = new Workspace();
        appSession.open("second@unibg.it", secondWorkspace);

        assertEquals("second@unibg.it", appSession.getCurrentUserEmail().orElseThrow());
        assertSame(secondWorkspace, appSession.requireWorkspace());
        assertEquals(0, appSession.requireStudyStats().getTotalReviews());
        assertFalse(appSession.hasUnsyncedPreferences());
    }

    /**
     * Ensures closing a session clears all held references and dirty flags and can
     * be safely invoked multiple times.
     */
    @Test
    void closeIsIdempotentAndClearsAllReferences() {
        appSession.open("user@unibg.it", new Workspace(), StudyStats.empty());
        appSession.markPreferencesDirty();

        appSession.close();
        appSession.close();

        assertFalse(appSession.isAuthenticated());
        assertTrue(appSession.getCurrentUserEmail().isEmpty());
        assertFalse(appSession.hasUnsyncedPreferences());
        assertThrows(IllegalStateException.class, appSession::requireWorkspace);
        assertThrows(IllegalStateException.class, appSession::requireStudyStats);
    }

    /**
     * Verifies that active-session checks rely on reference identity rather than
     * structural equality so replaced empty sessions are detected reliably.
     */
    @Test
    void isActiveChecksReferenceIdentity() {
        Workspace activeWorkspace = new Workspace();
        StudyStats activeStats = StudyStats.empty();
        Workspace otherEmptyWorkspace = new Workspace();
        StudyStats otherEmptyStats = StudyStats.empty();

        appSession.open("user@unibg.it", activeWorkspace, activeStats);

        assertTrue(appSession.isActiveWorkspace(activeWorkspace));
        assertFalse(appSession.isActiveWorkspace(otherEmptyWorkspace));
        assertFalse(appSession.isActiveWorkspace(null));

        assertTrue(appSession.isActiveSession(activeWorkspace, activeStats));
        assertFalse(appSession.isActiveSession(otherEmptyWorkspace, activeStats));
        assertFalse(appSession.isActiveSession(activeWorkspace, otherEmptyStats));
        assertFalse(appSession.isActiveSession(null, activeStats));
        assertFalse(appSession.isActiveSession(activeWorkspace, null));

        appSession.close();
        assertFalse(appSession.isActiveWorkspace(activeWorkspace));
        assertFalse(appSession.isActiveSession(activeWorkspace, activeStats));
    }

    /**
     * Ensures invalid opening arguments fail fast without leaving a partially
     * initialized session.
     */
    @Test
    void openRejectsBlankEmailOrNullCollaborators() {
        Workspace workspace = new Workspace();
        StudyStats stats = StudyStats.empty();

        assertThrows(IllegalArgumentException.class, () -> appSession.open(null, workspace, stats));
        assertThrows(IllegalArgumentException.class, () -> appSession.open("   ", workspace, stats));
        assertThrows(NullPointerException.class, () -> appSession.open("user@unibg.it", null, stats));
        assertThrows(NullPointerException.class, () -> appSession.open("user@unibg.it", workspace, null));
        assertFalse(appSession.isAuthenticated());
    }
}
