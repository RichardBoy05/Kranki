package it.unibg.kranki.core.fake;

import java.util.Optional;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.port.AuthGateway;

/**
 * In-memory fake implementation of {@link AuthGateway} for testing
 * authentication orchestration without communicating with Firebase.
 *
 * <p>
 * Tracks invocation counts, submitted credentials, and persisted session state,
 * and supports deterministic injection of {@link AuthException} failures on
 * {@code register} and {@code login}.
 * </p>
 */
public class FakeAuthGateway implements AuthGateway {

    private Optional<String> storedSessionEmail = Optional.empty();
    private String lastRegisteredEmail;
    private String lastRegisteredPassword;
    private String lastLoggedInEmail;
    private String lastLoggedInPassword;
    private int registerCalls;
    private int loginCalls;
    private int restoreCalls;
    private int logoutCalls;
    private AuthException authFailure;

    /**
     * Creates a fake authentication gateway with no active stored session.
     */
    public FakeAuthGateway() {
        // Initialized with empty session state and zero counters.
    }

    @Override
    public void register(String email, String password) throws AuthException {
        registerCalls++;
        lastRegisteredEmail = email;
        lastRegisteredPassword = password;
        // Throw after recording the attempt so tests can verify delegation,
        // without opening a stored session on failure.
        throwIfConfigured();
        storedSessionEmail = Optional.ofNullable(email);
    }

    @Override
    public void login(String email, String password) throws AuthException {
        loginCalls++;
        lastLoggedInEmail = email;
        lastLoggedInPassword = password;
        throwIfConfigured();
        storedSessionEmail = Optional.ofNullable(email);
    }

    @Override
    public Optional<String> restoreSession() {
        restoreCalls++;
        return storedSessionEmail;
    }

    @Override
    public void logout() {
        logoutCalls++;
        storedSessionEmail = Optional.empty();
    }

    /**
     * Pre-configures the email returned by {@link #restoreSession()}, or clears it
     * when {@code null} is supplied.
     *
     * @param email email to simulate as persisted locally, or {@code null} for no
     *              stored session
     */
    public void setStoredSessionEmail(String email) {
        this.storedSessionEmail = Optional.ofNullable(email);
    }

    /**
     * Configures an {@link AuthException} to be thrown on subsequent
     * {@link #register} and {@link #login} calls, or clears failure injection when
     * {@code null}.
     *
     * @param authFailure exception to inject, or {@code null} to restore normal
     *                    behavior
     */
    public void setAuthFailure(AuthException authFailure) {
        this.authFailure = authFailure;
    }

    /**
     * Returns the email passed to the most recent {@link #register} call, if any.
     *
     * @return last registered email, or {@code null} if never called
     */
    public String getLastRegisteredEmail() {
        return lastRegisteredEmail;
    }

    /**
     * Returns the password passed to the most recent {@link #register} call, if
     * any.
     *
     * @return last registered password, or {@code null} if never called
     */
    public String getLastRegisteredPassword() {
        return lastRegisteredPassword;
    }

    /**
     * Returns the email passed to the most recent {@link #login} call, if any.
     *
     * @return last login email, or {@code null} if never called
     */
    public String getLastLoggedInEmail() {
        return lastLoggedInEmail;
    }

    /**
     * Returns the password passed to the most recent {@link #login} call, if any.
     *
     * @return last login password, or {@code null} if never called
     */
    public String getLastLoggedInPassword() {
        return lastLoggedInPassword;
    }

    /**
     * Returns the email currently stored as an active persisted session, if any.
     *
     * @return {@link Optional} containing the stored session email
     */
    public Optional<String> getStoredSessionEmail() {
        return storedSessionEmail;
    }

    /**
     * Returns how many times {@link #register} was invoked.
     *
     * @return registration invocation count
     */
    public int getRegisterCalls() {
        return registerCalls;
    }

    /**
     * Returns how many times {@link #login} was invoked.
     *
     * @return login invocation count
     */
    public int getLoginCalls() {
        return loginCalls;
    }

    /**
     * Returns how many times {@link #restoreSession} was invoked.
     *
     * @return session restoration invocation count
     */
    public int getRestoreCalls() {
        return restoreCalls;
    }

    /**
     * Returns how many times {@link #logout} was invoked.
     *
     * @return logout invocation count
     */
    public int getLogoutCalls() {
        return logoutCalls;
    }

    /**
     * Throws the configured authentication exception when failure injection is
     * active.
     *
     * @throws AuthException configured simulated failure
     */
    private void throwIfConfigured() throws AuthException {
        if (authFailure != null) {
            throw authFailure;
        }
    }
}
