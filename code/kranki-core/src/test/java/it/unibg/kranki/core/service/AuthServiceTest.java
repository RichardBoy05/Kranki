package it.unibg.kranki.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.fake.FakeAuthGateway;
import it.unibg.kranki.core.fake.FakeLocalRepository;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Orchestration unit tests for {@link AuthService} covering credential
 * delegation, local workspace/statistics loading, rollback on storage failure,
 * non-blocking session restoration, and logout.
 *
 * <p>
 * Requirements: REQ-01, REQ-02.
 * </p>
 */
class AuthServiceTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-15T10:00:00Z");

    private AppSession appSession;
    private FakeAuthGateway authGateway;
    private FakeLocalRepository localRepository;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        appSession = new AppSession();
        authGateway = new FakeAuthGateway();
        localRepository = new FakeLocalRepository();
        authService = new AuthService(appSession, authGateway, localRepository);
    }

    /**
     * Verifies that registration trims the email before delegating to the gateway
     * and opens the session with both workspace and study statistics loaded from
     * local storage.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: register delegates normalized email and loads local data")
    void registerNormalizesEmailDelegatesAndOpensSessionWithLocalData() throws Exception {
        Workspace workspace = new Workspace();
        workspace.createDeck("Software Engineering", FIXED_INSTANT);
        StudyStats stats = StudyStats.empty();
        stats.recordReview(LocalDate.of(2026, 10, 15), ReviewRating.GOOD, 2_000L, true);
        localRepository.setWorkspaceToLoad(workspace);
        localRepository.setStatsToLoad(stats);

        authService.register("  user@unibg.it  ", "secret123");

        assertEquals(1, authGateway.getRegisterCalls());
        assertEquals("user@unibg.it", authGateway.getLastRegisteredEmail());
        assertEquals("secret123", authGateway.getLastRegisteredPassword());
        assertTrue(authService.isAuthenticated());
        assertEquals(Optional.of("user@unibg.it"), authService.getCurrentUserEmail());
        assertSame(workspace, appSession.requireWorkspace());
        assertSame(stats, appSession.requireStudyStats());
    }

    /**
     * Ensures invalid email or password inputs fail client-side validation without
     * ever invoking the authentication gateway or opening a session.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: invalid credentials are rejected before calling AuthGateway")
    void invalidCredentialsAreRejectedBeforeCallingGateway() {
        ValidationException emailError = assertThrows(ValidationException.class,
                () -> authService.register("invalid-email", "secret123"));
        assertEquals(ErrorCode.AUTH_INVALID_EMAIL, emailError.getErrorCode());

        ValidationException weakPasswordError = assertThrows(ValidationException.class,
                () -> authService.register("user@unibg.it", "123"));
        assertEquals(ErrorCode.AUTH_WEAK_PASSWORD, weakPasswordError.getErrorCode());

        ValidationException emptyPasswordError = assertThrows(ValidationException.class,
                () -> authService.login("user@unibg.it", "   "));
        assertEquals(ErrorCode.AUTH_PASSWORD_EMPTY, emptyPasswordError.getErrorCode());

        assertEquals(0, authGateway.getRegisterCalls());
        assertEquals(0, authGateway.getLoginCalls());
        assertFalse(authService.isAuthenticated());
    }

    /**
     * Verifies that valid login opens the session with loaded local state, while a
     * gateway rejection propagates the original error code without opening the
     * session.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: login opens session on success and propagates gateway errors")
    void loginOpensSessionAndPropagatesGatewayFailure() throws Exception {
        authGateway.setAuthFailure(new AuthException(ErrorCode.AUTH_INVALID_CREDENTIALS, "Wrong password"));
        AuthException failure = assertThrows(AuthException.class, () -> authService.login("user@unibg.it", "wrong"));
        assertEquals(ErrorCode.AUTH_INVALID_CREDENTIALS, failure.getErrorCode());
        assertFalse(authService.isAuthenticated());

        authGateway.setAuthFailure(null);
        Workspace workspace = new Workspace();
        StudyStats stats = StudyStats.empty();
        localRepository.setWorkspaceToLoad(workspace);
        localRepository.setStatsToLoad(stats);

        authService.login("user@unibg.it", "secret123");

        assertTrue(authService.isAuthenticated());
        assertSame(workspace, appSession.requireWorkspace());
        assertSame(stats, appSession.requireStudyStats());
    }

    /**
     * Ensures that if loading local workspace or study statistics fails after
     * authentication, the error is wrapped in {@link AuthException} preserving its
     * storage error code and both session and gateway state are rolled back.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: login rolls back auth and wraps StorageException")
    void loginRollsBackAuthAndWrapsStorageFailure() {
        localRepository.setLoadWorkspaceFailure(new StorageException(ErrorCode.STORAGE_READ_FAILED, "Corrupted deck"));
        AuthException workspaceFailure = assertThrows(AuthException.class,
                () -> authService.login("user@unibg.it", "secret123"));
        assertEquals(ErrorCode.STORAGE_READ_FAILED, workspaceFailure.getErrorCode());
        assertFalse(authService.isAuthenticated());
        assertEquals(1, authGateway.getLogoutCalls());

        localRepository.setLoadWorkspaceFailure(null);
        localRepository.setLoadStatsFailure(new StorageException(ErrorCode.STORAGE_READ_FAILED, "Corrupted stats"));
        AuthException statsFailure = assertThrows(AuthException.class,
                () -> authService.login("user@unibg.it", "secret123"));
        assertEquals(ErrorCode.STORAGE_READ_FAILED, statsFailure.getErrorCode());
        assertFalse(authService.isAuthenticated());
        assertEquals(2, authGateway.getLogoutCalls());
    }

    /**
     * Ensures session restoration returns empty and defensively closes any
     * previously active in-memory session when no stored email exists.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: restoreSession without stored email closes session")
    void restoreSessionWithoutStoredEmailClosesSessionAndReturnsEmpty() {
        appSession.open("previous@unibg.it", new Workspace(), StudyStats.empty());
        authGateway.setStoredSessionEmail(null);

        Optional<String> restored = authService.restoreSession();

        assertTrue(restored.isEmpty());
        assertFalse(authService.isAuthenticated());
    }

    /**
     * Verifies that session restoration opens {@link AppSession} with persisted
     * workspace and study statistics when a stored session exists.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: restoreSession loads workspace and study statistics")
    void restoreSessionLoadsWorkspaceAndStatsOnSuccess() {
        Workspace workspace = new Workspace();
        StudyStats stats = StudyStats.empty();
        localRepository.setWorkspaceToLoad(workspace);
        localRepository.setStatsToLoad(stats);
        authGateway.setStoredSessionEmail("restored@unibg.it");

        Optional<String> restored = authService.restoreSession();

        assertEquals(Optional.of("restored@unibg.it"), restored);
        assertTrue(authService.isAuthenticated());
        assertSame(workspace, appSession.requireWorkspace());
        assertSame(stats, appSession.requireStudyStats());
    }

    /**
     * Ensures corrupted local workspace or statistics files do not crash startup
     * restoration: the auto-login session is cleared and empty is returned.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: restoreSession clears session gracefully on storage failure")
    void restoreSessionDoesNotBlockAndClearsSessionOnStorageFailure() {
        authGateway.setStoredSessionEmail("user@unibg.it");
        localRepository.setLoadWorkspaceFailure(new StorageException(ErrorCode.STORAGE_READ_FAILED, "Corrupted deck"));

        assertTrue(authService.restoreSession().isEmpty());
        assertFalse(authService.isAuthenticated());
        assertEquals(1, authGateway.getLogoutCalls());

        // Re-seed stored email because the previous rollback cleared it via logout().
        authGateway.setStoredSessionEmail("user@unibg.it");
        localRepository.setLoadWorkspaceFailure(null);
        localRepository.setLoadStatsFailure(new StorageException(ErrorCode.STORAGE_READ_FAILED, "Corrupted stats"));

        assertTrue(authService.restoreSession().isEmpty());
        assertFalse(authService.isAuthenticated());
        assertEquals(2, authGateway.getLogoutCalls());
    }

    /**
     * Verifies that logging out closes the in-memory session and delegates logout
     * to {@link FakeAuthGateway}.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: logout closes AppSession and clears gateway session")
    void logoutClosesSessionAndDelegatesToGateway() throws Exception {
        authService.login("user@unibg.it", "secret123");

        authService.logout();

        assertFalse(authService.isAuthenticated());
        assertEquals(1, authGateway.getLogoutCalls());
        assertTrue(authGateway.getStoredSessionEmail().isEmpty());
    }
}
