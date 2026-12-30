package it.unibg.kranki.core.service;

import java.util.Objects;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.port.AuthGateway;
import it.unibg.kranki.core.port.LocalRepository;

/**
 * Application service coordinating user registration, login, session
 * restoration, and logout, enforcing input validation before delegating to
 * {@link AuthGateway} and loading the user's {@link Workspace} and
 * {@link StudyStats} into {@link AppSession}.
 *
 * <p>
 * Requirements: REQ-01.
 * </p>
 */
public class AuthService {

    private static final Logger LOG = LogManager.getLogger(AuthService.class);
    private static final int MIN_PASSWORD_LENGTH = 6;

    private final AppSession appSession;
    private final AuthGateway authGateway;
    private final LocalRepository localRepository;

    /**
     * Creates an authentication service backed by the given {@link AppSession},
     * {@link AuthGateway}, and {@link LocalRepository}.
     *
     * @param appSession      shared session holder storing the authenticated user
     *                        and active workspace
     * @param authGateway     port implementation handling persistence and remote
     *                        authentication
     * @param localRepository port implementation loading the user's local workspace
     *                        and study statistics
     */
    public AuthService(AppSession appSession, AuthGateway authGateway, LocalRepository localRepository) {
        this.appSession = Objects.requireNonNull(appSession, "appSession must not be null");
        this.authGateway = Objects.requireNonNull(authGateway, "authGateway must not be null");
        this.localRepository = Objects.requireNonNull(localRepository, "localRepository must not be null");
    }

    /**
     * Validates credentials, registers a new user account, loads the local
     * workspace and study statistics, and activates the session.
     *
     * @param email    user email address
     * @param password chosen password (at least 6 characters)
     * @throws ValidationException if email or password fails domain validation
     *                             rules
     * @throws AuthException       if registration fails at the authentication
     *                             provider or loading local data fails
     */
    public synchronized void register(String email, String password) throws ValidationException, AuthException {
        String normalizedEmail = validateAndNormalizeEmail(email);
        validatePasswordForRegister(password); // we don't save the password!

        authGateway.register(normalizedEmail, password);
        activateWorkspaceSession(normalizedEmail);
    }

    /**
     * Validates credentials, authenticates an existing user, loads the local
     * workspace and study statistics, and activates the session.
     *
     * @param email    user email address
     * @param password user password
     * @throws ValidationException if email or password is blank or email format is
     *                             invalid
     * @throws AuthException       if authentication fails at the authentication
     *                             provider or loading local data fails
     */
    public synchronized void login(String email, String password) throws ValidationException, AuthException {
        String normalizedEmail = validateAndNormalizeEmail(email);
        validatePasswordNotBlank(password);

        authGateway.login(normalizedEmail, password);
        activateWorkspaceSession(normalizedEmail);
    }

    /**
     * Attempts to restore a previously persisted session at application startup and
     * load its local workspace and study statistics. If loading local data fails,
     * the failure is logged and the auto-login session is cleared without blocking
     * startup.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     *
     * @return an {@link Optional} with the authenticated user's email if restored,
     *         or {@link Optional#empty()} otherwise
     */
    public synchronized Optional<String> restoreSession() {
        Optional<String> restoredEmail = authGateway.restoreSession();
        if (restoredEmail.isEmpty()) {
            appSession.close();
            return Optional.empty();
        }
        try {
            Workspace workspace = localRepository.loadWorkspace();
            StudyStats studyStats = localRepository.loadStats();
            appSession.open(restoredEmail.get(), workspace, studyStats);
            return restoredEmail;
        } catch (StorageException e) {
            LOG.error("Failed to load local workspace or study statistics during session restore; clearing session", e);
            clearSessionState();
            return Optional.empty();
        }
    }

    /**
     * Logs out the current user and clears the active session state.
     */
    public synchronized void logout() {
        clearSessionState();
    }

    /**
     * Returns the email address of the currently authenticated user, if any.
     *
     * @return an {@link Optional} containing the current user's email, or empty if
     *         logged out
     */
    public Optional<String> getCurrentUserEmail() {
        return appSession.getCurrentUserEmail();
    }

    /**
     * Checks whether a user session is currently active.
     *
     * @return {@code true} if an authenticated user is present, {@code false}
     *         otherwise
     */
    public boolean isAuthenticated() {
        return appSession.isAuthenticated();
    }

    /**
     * Loads the active user's workspace and study statistics from local storage and
     * opens {@link AppSession}, rolling back authentication state if storage
     * reading fails.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     *
     * @param email authenticated user's normalized email
     * @throws AuthException wrapping the underlying {@link ErrorCode} if local data
     *                       loading fails
     */
    private void activateWorkspaceSession(String email) throws AuthException {
        try {
            Workspace workspace = localRepository.loadWorkspace();
            StudyStats studyStats = localRepository.loadStats();
            appSession.open(email, workspace, studyStats);
        } catch (StorageException e) {
            LOG.error("Failed to load local workspace or study statistics after authentication", e);
            clearSessionState();
            throw new AuthException(e.getErrorCode(), "Failed to load local workspace or study statistics", e);
        }
    }

    /**
     * Clears both the in-memory workspace session and the gateway session state.
     */
    private void clearSessionState() {
        appSession.close();
        authGateway.logout();
    }

    private static String validateAndNormalizeEmail(String email) throws ValidationException {
        if (email == null || email.isBlank()) {
            throw new ValidationException(ErrorCode.AUTH_EMAIL_EMPTY, "Email must not be null or blank");
        }
        String trimmed = email.trim();
        if (!isValidEmailFormat(trimmed)) {
            throw new ValidationException(ErrorCode.AUTH_INVALID_EMAIL, "Invalid email format");
        }
        return trimmed;
    }

    private static boolean isValidEmailFormat(String email) {
        if (email.chars().anyMatch(Character::isWhitespace)) {
            return false;
        }
        int atIndex = email.indexOf('@');
        int lastAtIndex = email.lastIndexOf('@');
        if (atIndex <= 0 || atIndex != lastAtIndex) {
            return false;
        }
        int lastDotIndex = email.lastIndexOf('.');
        if (lastDotIndex <= atIndex + 1 || lastDotIndex >= email.length() - 1) {
            return false;
        }
        return email.indexOf("..", atIndex) < 0;
    }

    private static void validatePasswordNotBlank(String password) throws ValidationException {
        if (password == null || password.isBlank()) {
            throw new ValidationException(ErrorCode.AUTH_PASSWORD_EMPTY, "Password must not be null or blank");
        }
    }

    private static void validatePasswordForRegister(String password) throws ValidationException {
        validatePasswordNotBlank(password);
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new ValidationException(ErrorCode.AUTH_WEAK_PASSWORD,
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters long");
        }
    }
}
