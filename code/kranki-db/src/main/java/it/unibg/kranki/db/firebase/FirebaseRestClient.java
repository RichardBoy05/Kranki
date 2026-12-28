package it.unibg.kranki.db.firebase;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.annotations.SerializedName;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.db.config.FirebaseConfig;

/**
 * Stateful HTTP client for communicating with Firebase REST APIs. Manages
 * in-memory authentication tokens and translates HTTP/network errors into
 * domain exceptions.
 *
 * <p>
 * Requirements: REQ-01, REQ-02.
 * </p>
 */
public class FirebaseRestClient {
    private static final Logger LOGGER = LogManager.getLogger(FirebaseRestClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10); // max time to establish connection
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15); // max time to receive an answer
    private static final long TOKEN_REFRESH_MARGIN_SECONDS = 60;
    private static final int HTTP_OK = 200;
    private static final int HTTP_SERVER_ERROR_MIN = 500;
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final String CONTENT_TYPE_JSON = "application/json";

    // We assign error codes to specific REST protocol's scenarios
    private static final Map<String, ErrorCode> AUTH_ERROR_MAP = Map.ofEntries(
            Map.entry("INVALID_LOGIN_CREDENTIALS", ErrorCode.AUTH_INVALID_CREDENTIALS),
            Map.entry("EMAIL_NOT_FOUND", ErrorCode.AUTH_INVALID_CREDENTIALS),
            Map.entry("INVALID_PASSWORD", ErrorCode.AUTH_INVALID_CREDENTIALS),
            Map.entry("MISSING_PASSWORD", ErrorCode.AUTH_INVALID_CREDENTIALS),
            Map.entry("EMAIL_EXISTS", ErrorCode.AUTH_EMAIL_ALREADY_EXISTS),
            Map.entry("INVALID_EMAIL", ErrorCode.AUTH_INVALID_EMAIL),
            Map.entry("MISSING_EMAIL", ErrorCode.AUTH_INVALID_EMAIL),
            Map.entry("WEAK_PASSWORD", ErrorCode.AUTH_WEAK_PASSWORD),
            Map.entry("USER_DISABLED", ErrorCode.AUTH_USER_DISABLED),
            Map.entry("TOO_MANY_ATTEMPTS_TRY_LATER", ErrorCode.AUTH_TOO_MANY_ATTEMPTS),
            Map.entry("TOKEN_EXPIRED", ErrorCode.AUTH_SESSION_EXPIRED),
            Map.entry("INVALID_REFRESH_TOKEN", ErrorCode.AUTH_SESSION_EXPIRED),
            Map.entry("USER_NOT_FOUND", ErrorCode.AUTH_SESSION_EXPIRED));

    private final FirebaseConfig config;
    private final HttpClient httpClient; // HTTP requests
    private final Gson gson;
    private String uid;
    private String idToken;
    private String refreshToken;
    private Instant tokenExpiresAt; // UTC instant (device independent)

    /**
     * Creates a client using the given Firebase configuration and a default
     * {@link HttpClient}.
     *
     * @param config the Firebase endpoints configuration
     */
    public FirebaseRestClient(FirebaseConfig config) {
        this(config, HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
    }

    /**
     * Creates a client with an explicit {@link HttpClient} (useful for testing).
     *
     * @param config     the Firebase endpoints configuration
     * @param httpClient the HTTP client used to execute REST requests
     */
    public FirebaseRestClient(FirebaseConfig config, HttpClient httpClient) {
        this.config = Objects.requireNonNull(config, "config must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.gson = new Gson();
    }

    /**
     * Registers a new user on Firebase Authentication and stores the resulting
     * tokens in memory.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @param email    the user's email address
     * @param password the user's chosen password
     * @throws AuthException if Firebase rejects the registration or a network error
     *                       occurs
     */
    void signUp(String email, String password) throws AuthException {
        authenticate(config.getSignUpUri(), email, password);
    }

    /**
     * Authenticates an existing user on Firebase Authentication and stores the
     * resulting tokens in memory.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @param email    the user's email address
     * @param password the user's password
     * @throws AuthException if credentials are invalid or a network error occurs
     */
    void signIn(String email, String password) throws AuthException {
        authenticate(config.getSignInUri(), email, password);
    }

    /**
     * Exchanges a persisted refresh token for a fresh ID token and updates the
     * in-memory session.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @param tokenToRefresh the refresh token to exchange
     * @throws AuthException if the token is missing/revoked or a network error
     *                       occurs
     */
    synchronized void refresh(String tokenToRefresh) throws AuthException {
        if (tokenToRefresh == null || tokenToRefresh.isBlank()) {
            throw new AuthException(ErrorCode.AUTH_SESSION_EXPIRED, "Missing refresh token");
        }
        String formBody = "grant_type=refresh_token&refresh_token="
                + URLEncoder.encode(tokenToRefresh, StandardCharsets.UTF_8); // encoding for correct interpretation

        HttpResponse<String> response = sendPost(config.getRefreshTokenUri(), "application/x-www-form-urlencoded",
                formBody);

        if (response.statusCode() != HTTP_OK) {
            throw buildAuthException(response.statusCode(), response.body());
        }

        RefreshResponse parsed = parseJson(response.body(), RefreshResponse.class);
        updateSessionTokens(parsed.userId(), parsed.idToken(), parsed.refreshToken(), parsed.expiresIn());
        LOGGER.debug("Firebase ID token refreshed for uid={}", uid);
    }

    /**
     * Loads minimal offline session data into memory without an active ID token.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @param uid          the authenticated user's identifier
     * @param refreshToken the persisted refresh token to use on future online
     *                     requests
     */
    synchronized void loadOfflineSession(String uid, String refreshToken) {
        this.uid = requireNonBlank(uid, "uid");
        this.refreshToken = requireNonBlank(refreshToken, "refreshToken");
        this.idToken = null;
        this.tokenExpiresAt = null;
    }

    /**
     * Clears all in-memory user and token state.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    synchronized void clearSession() {
        this.uid = null;
        this.idToken = null;
        this.refreshToken = null;
        this.tokenExpiresAt = null;
    }

    /**
     * Returns the current user's Firebase identifier.
     *
     * @return the user UID, or {@code null} if no session is loaded
     */
    synchronized String getUid() {
        return uid;
    }

    /**
     * Returns the current refresh token stored in memory.
     *
     * @return the refresh token, or {@code null} if no session is loaded
     */
    synchronized String getRefreshToken() {
        return refreshToken;
    }

    /**
     * Checks whether an unexpired ID token (with safety margin) is currently
     * available in memory.
     *
     * @return {@code true} if a valid ID token is present, {@code false} otherwise
     */
    synchronized boolean hasValidIdToken() {
        return idToken != null && tokenExpiresAt != null
                && Instant.now().isBefore(tokenExpiresAt.minusSeconds(TOKEN_REFRESH_MARGIN_SECONDS));
    }

    /**
     * Executes an authenticated HTTP {@code GET} against the specified Firebase
     * RTDB node.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @param nodePath relative database node path (e.g.
     *                 {@code "users/<uid>/decksIndex"})
     * @return the raw JSON response body (may be {@code "null"} if the node does
     *         not exist)
     * @throws SyncException if network communication fails or Firebase returns an
     *                       error status
     * @throws AuthException if no valid session exists or token refresh is rejected
     */
    String getRtdb(String nodePath) throws SyncException, AuthException {
        return executeRtdbRequest("GET", nodePath, null);
    }

    /**
     * Executes an authenticated HTTP {@code PUT} to write or replace a Firebase
     * RTDB node.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @param nodePath relative database node path
     * @param jsonBody serialized JSON payload to write
     * @throws SyncException if network communication fails or Firebase returns an
     *                       error status
     * @throws AuthException if no valid session exists or token refresh is rejected
     */
    void putRtdb(String nodePath, String jsonBody) throws SyncException, AuthException {
        Objects.requireNonNull(jsonBody, "jsonBody must not be null");
        executeRtdbRequest("PUT", nodePath, jsonBody);
    }

    /**
     * Executes an authenticated HTTP {@code DELETE} to remove a Firebase RTDB node.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @param nodePath relative database node path
     * @throws SyncException if network communication fails or Firebase returns an
     *                       error status
     * @throws AuthException if no valid session exists or token refresh is rejected
     */
    void deleteRtdb(String nodePath) throws SyncException, AuthException {
        executeRtdbRequest("DELETE", nodePath, null);
    }

    private void authenticate(URI endpoint, String email, String password) throws AuthException {
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(password, "password must not be null");

        String jsonBody = gson.toJson(new AuthRequest(email, password, true));
        HttpResponse<String> response = sendPost(endpoint, CONTENT_TYPE_JSON, jsonBody);

        if (response.statusCode() != HTTP_OK) {
            throw buildAuthException(response.statusCode(), response.body());
        }

        AuthResponse parsed = parseJson(response.body(), AuthResponse.class);
        updateSessionTokens(parsed.localId(), parsed.idToken(), parsed.refreshToken(), parsed.expiresIn());
        LOGGER.info("Firebase authentication succeeded for uid={}", uid);
    }

    private HttpResponse<String> sendPost(URI uri, String contentType, String body) throws AuthException {
        HttpRequest request = HttpRequest.newBuilder().uri(uri).timeout(REQUEST_TIMEOUT)
                .header("Content-Type", contentType).POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            LOGGER.warn("Network error communicating with Firebase Auth", e);
            throw new AuthException(ErrorCode.NETWORK_UNAVAILABLE, "Unable to reach authentication service", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthException(ErrorCode.NETWORK_UNAVAILABLE, "Authentication request interrupted", e);
        }
    }

    private <T> T parseJson(String json, Class<T> targetClass) throws AuthException {
        try {
            T parsed = gson.fromJson(json, targetClass);
            if (parsed == null) {
                throw new AuthException(ErrorCode.NETWORK_UNAVAILABLE, "Empty response from Firebase");
            }
            return parsed;
        } catch (JsonSyntaxException e) {
            LOGGER.warn("Invalid JSON received from Firebase Auth", e);
            throw new AuthException(ErrorCode.NETWORK_UNAVAILABLE, "Malformed response from Firebase", e);
        }
    }

    private void updateSessionTokens(String newUid, String newIdToken, String newRefreshToken, String expiresIn)
            throws AuthException {
        if (isBlank(newUid) || isBlank(newIdToken) || isBlank(newRefreshToken)) {
            throw new AuthException(ErrorCode.NETWORK_UNAVAILABLE, "Incomplete authentication response");
        }
        long expiresSeconds = parseExpiresIn(expiresIn);
        this.uid = newUid;
        this.idToken = newIdToken;
        this.refreshToken = newRefreshToken;
        this.tokenExpiresAt = Instant.now().plusSeconds(expiresSeconds);
    }

    private long parseExpiresIn(String expiresIn) throws AuthException {
        try {
            return Long.parseLong(expiresIn);
        } catch (NumberFormatException e) {
            throw new AuthException(ErrorCode.AUTH_FAILED, "Invalid token expiration value", e);
        }
    }

    private AuthException buildAuthException(int statusCode, String responseBody) {
        if (statusCode >= HTTP_SERVER_ERROR_MIN) {
            LOGGER.warn("Firebase Auth service unavailable with HTTP {}", statusCode);
            return new AuthException(ErrorCode.NETWORK_UNAVAILABLE,
                    "Authentication service temporarily unavailable (HTTP " + statusCode + ")");
        }

        String firebaseMessage = extractFirebaseErrorMessage(responseBody);
        String errorKey = extractErrorKey(firebaseMessage);
        ErrorCode errorCode = AUTH_ERROR_MAP.getOrDefault(errorKey, ErrorCode.AUTH_FAILED);

        LOGGER.warn("Firebase Auth returned HTTP {} ({})", statusCode, errorKey);
        return new AuthException(errorCode, "Firebase authentication failed: " + errorKey);
    }

    private String extractFirebaseErrorMessage(String responseBody) {
        if (isBlank(responseBody)) {
            return "";
        }
        try {
            FirebaseErrorWrapper wrapper = gson.fromJson(responseBody, FirebaseErrorWrapper.class);
            if (wrapper != null && wrapper.error() != null && wrapper.error().message() != null) {
                return wrapper.error().message();
            }
        } catch (JsonSyntaxException e) {
            LOGGER.debug("Non-JSON error body from Firebase Auth", e);
        }
        return "";
    }

    private static String extractErrorKey(String firebaseMessage) {
        int colonIndex = firebaseMessage.indexOf(':');
        String rawKey = (colonIndex >= 0) ? firebaseMessage.substring(0, colonIndex) : firebaseMessage;
        return rawKey.trim();
    }

    private String executeRtdbRequest(String method, String nodePath, String jsonBody)
            throws SyncException, AuthException {
        String validToken = ensureValidIdToken();
        HttpResponse<String> response = sendRtdbHttp(method, nodePath, jsonBody, validToken);

        if (response.statusCode() == HTTP_UNAUTHORIZED) {
            LOGGER.info("RTDB returned 401; attempting silent token refresh");
            String refreshedToken = forceRefreshForRtdb();
            response = sendRtdbHttp(method, nodePath, jsonBody, refreshedToken);
        }

        if (response.statusCode() == HTTP_UNAUTHORIZED) {
            clearSession();
            throw new AuthException(ErrorCode.AUTH_SESSION_EXPIRED, "Session rejected by Firebase Realtime Database");
        }
        if (response.statusCode() != HTTP_OK) {
            throw buildSyncException(method, nodePath, response.statusCode());
        }
        return response.body();
    }

    private synchronized String ensureValidIdToken() throws SyncException, AuthException {
        if (hasValidIdToken()) {
            return idToken;
        }
        return forceRefreshForRtdb();
    }

    private synchronized String forceRefreshForRtdb() throws SyncException, AuthException {
        if (isBlank(refreshToken)) {
            clearSession();
            throw new AuthException(ErrorCode.AUTH_SESSION_EXPIRED, "No active authenticated session");
        }
        try {
            refresh(refreshToken);
            return idToken;
        } catch (AuthException e) {
            if (e.getErrorCode() == ErrorCode.NETWORK_UNAVAILABLE) {
                throw new SyncException(ErrorCode.NETWORK_UNAVAILABLE,
                        "Network unavailable while refreshing authentication token", e);
            }
            if (e.getErrorCode() == ErrorCode.AUTH_SESSION_EXPIRED
                    || e.getErrorCode() == ErrorCode.AUTH_USER_DISABLED) {
                clearSession();
                throw e;
            }
            throw new SyncException(ErrorCode.SYNC_FAILED, "Failed to refresh session for synchronization", e);
        }
    }

    private HttpResponse<String> sendRtdbHttp(String method, String nodePath, String jsonBody, String token)
            throws SyncException {
        URI uri = config.getRtdbUri(nodePath, token);
        HttpRequest.Builder builder = HttpRequest.newBuilder().uri(uri).timeout(REQUEST_TIMEOUT);

        if (jsonBody != null) {
            builder.header("Content-Type", CONTENT_TYPE_JSON).method(method,
                    HttpRequest.BodyPublishers.ofString(jsonBody));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }

        try {
            return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            LOGGER.warn("Network error during RTDB {} on {}", method, nodePath, e);
            throw new SyncException(ErrorCode.NETWORK_UNAVAILABLE, "Unable to reach Firebase Realtime Database", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SyncException(ErrorCode.SYNC_FAILED, "Database request interrupted", e);
        }
    }

    private static SyncException buildSyncException(String method, String nodePath, int statusCode) {
        LOGGER.warn("RTDB {} {} failed with HTTP {}", method, nodePath, statusCode);
        if (statusCode >= HTTP_SERVER_ERROR_MIN) {
            return new SyncException(ErrorCode.NETWORK_UNAVAILABLE,
                    "Firebase Realtime Database temporarily unavailable (HTTP " + statusCode + ")");
        }
        return new SyncException(ErrorCode.SYNC_FAILED,
                "Firebase Realtime Database request failed (HTTP " + statusCode + ")");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value;
    }

    private record AuthRequest(String email, String password, boolean returnSecureToken) {
    }

    private record AuthResponse(String localId, String idToken, String refreshToken, String expiresIn) {
    }

    private record RefreshResponse(@SerializedName("id_token") String idToken,
            @SerializedName("refresh_token") String refreshToken, @SerializedName("expires_in") String expiresIn,
            @SerializedName("user_id") String userId) {
    }

    private record FirebaseErrorWrapper(FirebaseError error) {
    }

    private record FirebaseError(int code, String message) {
    }
}
