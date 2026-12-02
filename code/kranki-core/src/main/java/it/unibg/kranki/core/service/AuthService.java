package it.unibg.kranki.core.service;

import java.util.Objects;
import java.util.Optional;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.port.AuthGateway;

/**
 * Application service coordinating user registration, login, session restoration,
 * and logout, enforcing input validation before delegating to {@link AuthGateway}.
 */
public class AuthService {
    private static final int MIN_PASSWORD_LENGTH = 6;
    private final AuthGateway authGateway;
    private volatile String currentUserEmail;

    /**
     * Creates an authentication service backed by the given {@link AuthGateway}.
     *
     * @param authGateway port implementation handling persistence and remote authentication
     */
    public AuthService(AuthGateway authGateway) {
        this.authGateway = Objects.requireNonNull(authGateway, "authGateway must not be null");
    }

    /**
     * Validates credentials, registers a new user account, and activates the session.
     *
     * @param email    user email address
     * @param password chosen password (at least 6 characters)
     * @throws ValidationException if email or password fails domain validation rules
     * @throws AuthException       if registration fails at the authentication provider
     */
    public void register(String email, String password) throws ValidationException, AuthException {
        String normalizedEmail = validateAndNormalizeEmail(email);
        validatePasswordForRegister(password); // we don't save the password!

        authGateway.register(normalizedEmail, password);
        this.currentUserEmail = normalizedEmail;
    }

    /**
     * Validates credentials, authenticates an existing user, and activates the session.
     *
     * @param email    user email address
     * @param password user password
     * @throws ValidationException if email or password is blank or email format is invalid
     * @throws AuthException       if authentication fails at the authentication provider
     */
    public void login(String email, String password) throws ValidationException, AuthException {
        String normalizedEmail = validateAndNormalizeEmail(email);
        validatePasswordNotBlank(password);

        authGateway.login(normalizedEmail, password);
        this.currentUserEmail = normalizedEmail;
    }

    /**
     * Attempts to restore a previously persisted session at application startup.
     *
     * @return an {@link Optional} with the authenticated user's email if restored,
     *         or {@link Optional#empty()} otherwise
     */
    public Optional<String> restoreSession() {
        Optional<String> restoredEmail = authGateway.restoreSession();
        this.currentUserEmail = restoredEmail.orElse(null);
        return restoredEmail;
    }

    /**
     * Logs out the current user and clears the active session state.
     */
    public void logout() {
        authGateway.logout();
        this.currentUserEmail = null;
    }

    /**
     * Returns the email address of the currently authenticated user, if any.
     *
     * @return an {@link Optional} containing the current user's email, or empty if logged out
     */
    public Optional<String> getCurrentUserEmail() {
        return Optional.ofNullable(currentUserEmail);
    }

    /**
     * Checks whether a user session is currently active.
     *
     * @return {@code true} if an authenticated user is present, {@code false} otherwise
     */
    public boolean isAuthenticated() {
        return currentUserEmail != null;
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
            throw new ValidationException(
                    ErrorCode.AUTH_WEAK_PASSWORD,
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters long");
        }
    }
}
