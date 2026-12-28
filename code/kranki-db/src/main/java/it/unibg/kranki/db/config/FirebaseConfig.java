package it.unibg.kranki.db.config;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Holds Firebase configuration properties and builds REST endpoint URIs.
 *
 * <p>
 * Requirements: REQ-01, REQ-02.
 * </p>
 */
public class FirebaseConfig {
    private static final String DEFAULT_PROPERTIES_FILE = "firebase.properties"; // standard declaration for a constant
    private static final String API_KEY_PROPERTY = "firebase.api.key";
    private static final String RTDB_URL_PROPERTY = "firebase.rtdb.url";
    private static final String AUTH_URL_PROPERTY = "firebase.auth.url";
    private static final String TOKEN_URL_PROPERTY = "firebase.token.url";
    private final String apiKey;
    private final String rtdbUrl;
    private final String authUrl;
    private final String tokenUrl;

    /**
     * Loads the Firebase configuration from {@code firebase.properties} on the
     * classpath.
     */
    public FirebaseConfig() {
        Properties props = loadProperties(DEFAULT_PROPERTIES_FILE);
        this.apiKey = requireNonBlank(props.getProperty(API_KEY_PROPERTY), API_KEY_PROPERTY);
        this.rtdbUrl = normalizeUrl(props.getProperty(RTDB_URL_PROPERTY), RTDB_URL_PROPERTY);
        this.authUrl = normalizeUrl(props.getProperty(AUTH_URL_PROPERTY), AUTH_URL_PROPERTY);
        this.tokenUrl = normalizeUrl(props.getProperty(TOKEN_URL_PROPERTY), TOKEN_URL_PROPERTY);
    }

    /**
     * Creates a configuration from explicit parameters for testing.
     */
    public FirebaseConfig(String apiKey, String rtdbUrl, String authUrl, String tokenUrl) {
        this.apiKey = requireNonBlank(apiKey, API_KEY_PROPERTY);
        this.rtdbUrl = normalizeUrl(rtdbUrl, RTDB_URL_PROPERTY);
        this.authUrl = normalizeUrl(authUrl, AUTH_URL_PROPERTY);
        this.tokenUrl = normalizeUrl(tokenUrl, TOKEN_URL_PROPERTY);
    }

    /**
     * Builds the Firebase Auth endpoint URI for registering a new user.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @return the sign-up REST endpoint {@link URI}
     */
    public URI getSignUpUri() {
        // URI.create checks that the address is syntactically valid
        return URI.create(authUrl + "/accounts:signUp?key=" + apiKey);
    }

    /**
     * Builds the Firebase Auth endpoint URI for signing in.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @return the sing-in REST endpoint {@link URI}
     */
    public URI getSignInUri() {
        return URI.create(authUrl + "/accounts:signInWithPassword?key=" + apiKey);
    }

    /**
     * Builds the Firebase Secure Token endpoint URI for refreshing an expired ID
     * token.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @return the token refresh REST endpoint {@link URI}
     */
    public URI getRefreshTokenUri() {
        return URI.create(tokenUrl + "/token?key=" + apiKey);
    }

    /**
     * Builds an authenticated Firebase Realtime Database REST endpoint URI for the
     * given node path.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @param nodePath relative database node path (e.g.
     *                 {@code "users/<uid>/decksIndex"})
     * @param idToken  valid Firebase ID token authenticating the request
     * @return the complete RTDB REST endpoint {@link URI}
     * 
     *         Note: nodePath = data path inside the RTDB
     */
    public URI getRtdbUri(String nodePath, String idToken) {
        String cleanPath = normalizeNodePath(nodePath);
        String validToken = requireNonBlank(idToken, "idToken");
        String encodedToken = URLEncoder.encode(validToken, StandardCharsets.UTF_8);
        return URI.create(rtdbUrl + "/" + cleanPath + ".json?auth=" + encodedToken);
    }

    /*
     * Why static: used in constructors, static methods are guaranteed not to
     * accidentally read an object's field that has not yet been initialized.
     */
    private static Properties loadProperties(String fileName) {
        Properties props = new Properties();
        // Search for firebase.properties in the classpath and open an InputStream to
        // read them
        // try-catch automatically closes the InputStream even if an exception is thrown
        try (InputStream input = FirebaseConfig.class.getClassLoader().getResourceAsStream(fileName)) {
            // if the file doesn't exist, getResourceAsStream returns null
            if (input == null) {
                throw new IllegalStateException("Configuration file not found: " + fileName);
            }
            props.load(input);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load configuration file: " + fileName, e);
        }
        return props;
    }

    private static String requireNonBlank(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing or blank property: " + propertyName);
        }
        return value.trim();
    }

    private static String normalizeUrl(String value, String propertyName) {
        String cleaned = requireNonBlank(value, propertyName);
        while (cleaned.endsWith("/")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        return cleaned;
    }

    private static String normalizeNodePath(String nodePath) {
        String cleaned = requireNonBlank(nodePath, "nodePath");
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        while (cleaned.endsWith("/")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        if (cleaned.endsWith(".json")) {
            cleaned = cleaned.substring(0, cleaned.length() - 5);
        }
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("nodePath must not be empty");
        }
        return cleaned;
    }
}
