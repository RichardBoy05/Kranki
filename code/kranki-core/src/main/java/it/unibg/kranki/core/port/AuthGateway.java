package it.unibg.kranki.core.port;

import java.util.Optional;
import it.unibg.kranki.core.exception.AuthException;

/**
 * Port interface defining authentication operations required by the core
 * application layer.
 *
 * <p>
 * Requirements: REQ-01.
 * </p>
 */
public interface AuthGateway {
    /**
     * Registers a new user account with the provided credentials and activates the
     * session.
     *
     * @param email    the user's email address
     * @param password the user's chosen password
     * @throws AuthException if registration fails (e.g., email already exists, weak
     *                       password, network error)
     */
    void register(String email, String password) throws AuthException; // public by default

    /**
     * Authenticates an existing user with email and password and activates the
     * session.
     *
     * @param email    the user's email address
     * @param password the user's password
     * @throws AuthException if authentication fails (e.g., invalid credentials,
     *                       network error)
     */
    void login(String email, String password) throws AuthException;

    /**
     * Attempts to restore a previously persisted user session at application
     * startup. Supports offline usage if a valid local session exists and the
     * network is unavailable.
     *
     * @return an {@link Optional} containing the authenticated user's email if a
     *         session was restored, or {@link Optional#empty()} if no valid session
     *         exists
     */
    Optional<String> restoreSession();

    /**
     * Signs out the current user and clears local session state without deleting
     * offline user data.
     */
    void logout();
}
