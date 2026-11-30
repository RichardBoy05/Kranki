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
import it.unibg.kranki.db.config.FirebaseConfig;

/**
 * Stateful HTTP client for communicating with Firebase REST APIs. Manages
 * in-memory authentication tokens and translates HTTP/network errors into
 * domain exceptions.
 */
public class FirebaseRestClient {
    private static final Logger LOGGER = LogManager.getLogger(FirebaseRestClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10); // max time to establish connection 
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15); // max time to receive an answer
    private static final long TOKEN_REFRESH_MARGIN_SECONDS = 60; 
    private static final int HTTP_OK = 200;
    private static final int HTTP_SERVER_ERROR_MIN = 500;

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
     * Registers a new user on Firebase Authentication and stores the resulting tokens in memory.
     *
     * @param email    the user's email address
     * @param password the user's chosen password
     * @throws AuthException if Firebase rejects the registration or a network error occurs
     */
    void signUp(String email, String password) throws AuthException {
        authenticate(config.getSignUpUri(), email, password);
    }

    /**
     * Authenticates an existing user on Firebase Authentication and stores the resulting tokens in memory.
     *
     * @param email    the user's email address
     * @param password the user's password
     * @throws AuthException if credentials are invalid or a network error occurs
     */
    void signIn(String email, String password) throws AuthException {
        authenticate(config.getSignInUri(), email, password);
    }
    
    /**
     * Exchanges a persisted refresh token for a fresh ID token and updates the in-memory session.
     *
     * @param tokenToRefresh the refresh token to exchange
     * @throws AuthException if the token is missing/revoked or a network error occurs
     */
    void refresh(String tokenToRefresh) throws AuthException {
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
     * @param uid          the authenticated user's identifier
     * @param refreshToken the persisted refresh token to use on future online requests
     */
    void loadOfflineSession(String uid, String refreshToken) {
        this.uid = requireNonBlank(uid, "uid");
        this.refreshToken = requireNonBlank(refreshToken, "refreshToken");
        this.idToken = null;
        this.tokenExpiresAt = null;
    }

    /**
     * Clears all in-memory user and token state.
     */
    void clearSession() {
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
    String getUid() {
        return uid;
    }

    /**
     * Returns the current refresh token stored in memory.
     *
     * @return the refresh token, or {@code null} if no session is loaded
     */
    String getRefreshToken() {
        return refreshToken;
    }

    /**
     * Checks whether an unexpired ID token (with safety margin) is currently available in memory.
     *
     * @return {@code true} if a valid ID token is present, {@code false} otherwise
     */
    boolean hasValidIdToken() {
        return idToken != null && tokenExpiresAt != null
                && Instant.now().isBefore(tokenExpiresAt.minusSeconds(TOKEN_REFRESH_MARGIN_SECONDS));
    }

    private void authenticate(URI endpoint, String email, String password) throws AuthException {
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(password, "password must not be null");

        String jsonBody = gson.toJson(new AuthRequest(email, password, true));
        HttpResponse<String> response = sendPost(endpoint, "application/json", jsonBody);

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
            return new AuthException(
                    ErrorCode.NETWORK_UNAVAILABLE,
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
