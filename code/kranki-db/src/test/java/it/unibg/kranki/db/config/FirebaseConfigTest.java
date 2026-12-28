package it.unibg.kranki.db.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link FirebaseConfig}.
 *
 * <p>
 * Requirements: REQ-01, REQ-02.
 * </p>
 */
class FirebaseConfigTest {
    private static final String API_KEY = "test-api-key";
    private static final String RTDB_URL = "https://kranki-test.firebaseio.com";
    private static final String AUTH_URL = "https://identitytoolkit.googleapis.com/v1";
    private static final String TOKEN_URL = "https://securetoken.googleapis.com/v1";

    /**
     * Verifies that the default constructor loads valid Firebase endpoint settings
     * from {@code firebase.properties} on the classpath.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: Loads default Firebase configuration from classpath properties")
    void loadsDefaultConfigurationFromClasspath() {
        FirebaseConfig config = new FirebaseConfig();

        assertNotNull(config.getSignUpUri());
        assertTrue(config.getSignUpUri().toString().contains("/accounts:signUp?key="));
        assertTrue(config.getSignInUri().toString().contains("/accounts:signInWithPassword?key="));
        assertTrue(config.getRefreshTokenUri().toString().contains("/token?key="));
        assertTrue(config.getRtdbUri("users/u1/decksIndex", "tok").toString()
                .endsWith("/users/u1/decksIndex.json?auth=tok"));
    }

    /**
     * Verifies that authentication and token refresh URIs trim the API key and
     * strip trailing slashes from configured base URLs.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Builds auth and refresh token URIs normalizing trailing slashes")
    void buildsAuthAndTokenUrisNormalizingTrailingSlashes() {
        FirebaseConfig config = new FirebaseConfig(" " + API_KEY + " ", RTDB_URL + "///", AUTH_URL + "/",
                TOKEN_URL + "//");

        assertEquals(URI.create(AUTH_URL + "/accounts:signUp?key=" + API_KEY), config.getSignUpUri());
        assertEquals(URI.create(AUTH_URL + "/accounts:signInWithPassword?key=" + API_KEY), config.getSignInUri());
        assertEquals(URI.create(TOKEN_URL + "/token?key=" + API_KEY), config.getRefreshTokenUri());
    }

    /**
     * Verifies that RTDB URIs normalize leading/trailing slashes and duplicate
     * {@code .json} suffixes while URL-encoding the authentication token.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Builds RTDB URI normalizing node path and URL-encoding token")
    void buildsRtdbUriNormalizingPathAndEncodingToken() {
        FirebaseConfig config = new FirebaseConfig(API_KEY, RTDB_URL + "/", AUTH_URL, TOKEN_URL);

        URI uri = config.getRtdbUri("///users/u1/decksIndex.json///", "tok+1/a=b");

        assertEquals(URI.create(RTDB_URL + "/users/u1/decksIndex.json?auth=tok%2B1%2Fa%3Db"), uri);
    }

    /**
     * Verifies that missing or blank configuration properties are rejected upon
     * construction.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: Rejects null or blank configuration properties")
    void rejectsMissingOrBlankConfigurationProperties() {
        assertThrows(IllegalArgumentException.class, () -> new FirebaseConfig(null, RTDB_URL, AUTH_URL, TOKEN_URL));
        assertThrows(IllegalArgumentException.class, () -> new FirebaseConfig("   ", RTDB_URL, AUTH_URL, TOKEN_URL));
        assertThrows(IllegalArgumentException.class, () -> new FirebaseConfig(API_KEY, " ", AUTH_URL, TOKEN_URL));
        assertThrows(IllegalArgumentException.class, () -> new FirebaseConfig(API_KEY, RTDB_URL, null, TOKEN_URL));
        assertThrows(IllegalArgumentException.class, () -> new FirebaseConfig(API_KEY, RTDB_URL, AUTH_URL, ""));
    }

    /**
     * Verifies that invalid RTDB node paths or blank ID tokens are rejected.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Rejects invalid RTDB node paths and blank ID tokens")
    void rejectsInvalidNodePathOrTokenInRtdbUri() {
        FirebaseConfig config = new FirebaseConfig(API_KEY, RTDB_URL, AUTH_URL, TOKEN_URL);

        assertThrows(IllegalArgumentException.class, () -> config.getRtdbUri(null, "tok"));
        assertThrows(IllegalArgumentException.class, () -> config.getRtdbUri("   ", "tok"));
        assertThrows(IllegalArgumentException.class, () -> config.getRtdbUri("///", "tok"));
        assertThrows(IllegalArgumentException.class, () -> config.getRtdbUri(".json", "tok"));
        assertThrows(IllegalArgumentException.class, () -> config.getRtdbUri("users/u1", null));
        assertThrows(IllegalArgumentException.class, () -> config.getRtdbUri("users/u1", "  "));
    }
}
