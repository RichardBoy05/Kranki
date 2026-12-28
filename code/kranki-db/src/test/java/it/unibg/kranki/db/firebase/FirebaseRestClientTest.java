package it.unibg.kranki.db.firebase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.db.config.FirebaseConfig;

/**
 * Unit tests for {@link FirebaseRestClient} using an embedded loopback HTTP
 * server.
 *
 * <p>
 * Requirements: REQ-01, REQ-02.
 * </p>
 */
class FirebaseRestClientTest {
    private HttpServer server;
    private boolean serverStopped;
    private FirebaseRestClient client;

    private final AtomicReference<StubResponse> authResponse = new AtomicReference<>();
    private final AtomicReference<StubResponse> tokenResponse = new AtomicReference<>();
    private final AtomicReference<RtdbHandler> rtdbHandler = new AtomicReference<>();
    private final AtomicReference<String> lastAuthPath = new AtomicReference<>();
    private final AtomicReference<String> lastRtdbMethod = new AtomicReference<>();
    private final AtomicReference<String> lastRtdbQuery = new AtomicReference<>();
    private final AtomicReference<String> lastRtdbBody = new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/auth", exchange -> {
            lastAuthPath.set(exchange.getRequestURI().getPath());
            exchange.getRequestBody().readAllBytes();
            StubResponse resp = authResponse.get();
            sendResponse(exchange, resp.status(), resp.body());
        });
        server.createContext("/token", exchange -> {
            exchange.getRequestBody().readAllBytes();
            StubResponse resp = tokenResponse.get();
            sendResponse(exchange, resp.status(), resp.body());
        });
        server.createContext("/rtdb", exchange -> {
            lastRtdbMethod.set(exchange.getRequestMethod());
            lastRtdbQuery.set(exchange.getRequestURI().getRawQuery());
            lastRtdbBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            StubResponse resp = rtdbHandler.get().handle(exchange.getRequestMethod(),
                    exchange.getRequestURI().getRawQuery());
            sendResponse(exchange, resp.status(), resp.body());
        });
        server.start();
        serverStopped = false;

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        FirebaseConfig config = new FirebaseConfig("test-key", baseUrl + "/rtdb", baseUrl + "/auth",
                baseUrl + "/token");
        client = new FirebaseRestClient(config);
    }

    @AfterEach
    void tearDown() {
        if (server != null && !serverStopped) {
            server.stop(0);
            serverStopped = true;
        }
    }

    /**
     * Verifies that sign-up and sign-in store UID, refresh token, and a valid ID
     * token in memory.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Stores tokens after successful sign-up and sign-in")
    void storesTokensAfterSignUpAndSignIn() throws AuthException {
        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-1\",\"idToken\":\"id-1\",\"refreshToken\":\"ref-1\",\"expiresIn\":\"3600\"}"));

        client.signUp("user@example.com", "secret123");
        assertEquals("/auth/accounts:signUp", lastAuthPath.get());
        assertEquals("uid-1", client.getUid());
        assertEquals("ref-1", client.getRefreshToken());
        assertTrue(client.hasValidIdToken());

        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-2\",\"idToken\":\"id-2\",\"refreshToken\":\"ref-2\",\"expiresIn\":\"3600\"}"));

        client.signIn("user2@example.com", "secret123");
        assertEquals("/auth/accounts:signInWithPassword", lastAuthPath.get());
        assertEquals("uid-2", client.getUid());
        assertEquals("ref-2", client.getRefreshToken());
        assertTrue(client.hasValidIdToken());
    }

    /**
     * Verifies token refresh updates in-memory credentials and rejects missing
     * refresh tokens.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Refreshes ID token and rejects blank refresh tokens")
    void refreshesTokenAndRejectsBlankRefreshToken() throws AuthException {
        AuthException missingEx = assertThrows(AuthException.class, () -> client.refresh("  "));
        assertEquals(ErrorCode.AUTH_SESSION_EXPIRED, missingEx.getErrorCode());

        tokenResponse.set(new StubResponse(200,
                "{\"user_id\":\"uid-9\",\"id_token\":\"new-id\",\"refresh_token\":\"new-ref\",\"expires_in\":\"3600\"}"));
        client.refresh("old-ref");

        assertEquals("uid-9", client.getUid());
        assertEquals("new-ref", client.getRefreshToken());
        assertTrue(client.hasValidIdToken());
    }

    /**
     * Verifies mapping of Firebase Auth HTTP error payloads and malformed responses
     * to typed {@link ErrorCode} values.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Maps Firebase Auth error codes, 5xx responses, and malformed JSON")
    void mapsFirebaseAuthErrorsToTypedErrorCodes() {
        authResponse.set(new StubResponse(400, "{\"error\":{\"code\":400,\"message\":\"INVALID_LOGIN_CREDENTIALS\"}}"));
        assertEquals(ErrorCode.AUTH_INVALID_CREDENTIALS,
                assertThrows(AuthException.class, () -> client.signIn("a@b.it", "wrong")).getErrorCode());

        authResponse.set(new StubResponse(400, "{\"error\":{\"code\":400,\"message\":\"EMAIL_EXISTS\"}}"));
        assertEquals(ErrorCode.AUTH_EMAIL_ALREADY_EXISTS,
                assertThrows(AuthException.class, () -> client.signUp("a@b.it", "secret123")).getErrorCode());

        authResponse.set(new StubResponse(400,
                "{\"error\":{\"code\":400,\"message\":\"WEAK_PASSWORD : Password should be at least 6 characters\"}}"));
        assertEquals(ErrorCode.AUTH_WEAK_PASSWORD,
                assertThrows(AuthException.class, () -> client.signUp("a@b.it", "123")).getErrorCode());

        authResponse.set(new StubResponse(400, "{\"error\":{\"code\":400,\"message\":\"UNKNOWN_PROVIDER_ERROR\"}}"));
        assertEquals(ErrorCode.AUTH_FAILED,
                assertThrows(AuthException.class, () -> client.signIn("a@b.it", "secret123")).getErrorCode());

        authResponse.set(new StubResponse(503, "Service Unavailable"));
        assertEquals(ErrorCode.NETWORK_UNAVAILABLE,
                assertThrows(AuthException.class, () -> client.signIn("a@b.it", "secret123")).getErrorCode());

        authResponse.set(new StubResponse(200, "{not-valid-json"));
        assertEquals(ErrorCode.NETWORK_UNAVAILABLE,
                assertThrows(AuthException.class, () -> client.signIn("a@b.it", "secret123")).getErrorCode());
    }

    /**
     * Verifies offline session loading and complete cleanup on session clear.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Loads offline session without ID token and clears all session state")
    void loadsOfflineSessionAndClearsSession() {
        client.loadOfflineSession("uid-off", "ref-off");
        assertEquals("uid-off", client.getUid());
        assertEquals("ref-off", client.getRefreshToken());
        assertFalse(client.hasValidIdToken());

        client.clearSession();
        assertNull(client.getUid());
        assertNull(client.getRefreshToken());
        assertFalse(client.hasValidIdToken());
    }

    /**
     * Verifies authenticated RTDB {@code GET}, {@code PUT}, and {@code DELETE}
     * requests transmit the expected HTTP method, auth token, and JSON payload.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Executes authenticated GET, PUT, and DELETE calls against RTDB")
    void executesAuthenticatedRtdbGetPutAndDelete() throws AuthException, SyncException {
        signInValidUser();
        rtdbHandler.set((method, query) -> new StubResponse(200, "{\"ok\":true}"));

        String body = client.getRtdb("users/uid-1/decksIndex");
        assertEquals("{\"ok\":true}", body);
        assertEquals("GET", lastRtdbMethod.get());
        assertEquals("auth=id-1", lastRtdbQuery.get());

        client.putRtdb("users/uid-1/meta/preferences", "{\"language\":\"EN\"}");
        assertEquals("PUT", lastRtdbMethod.get());
        assertEquals("{\"language\":\"EN\"}", lastRtdbBody.get());

        client.deleteRtdb("users/uid-1/decks/d1");
        assertEquals("DELETE", lastRtdbMethod.get());
    }

    /**
     * Verifies that an HTTP {@code 401} from RTDB triggers a silent token refresh
     * and retries the request, while a second {@code 401} clears the session and
     * throws {@link ErrorCode#AUTH_SESSION_EXPIRED}.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: Silently refreshes token on 401 and expires session on repeated 401")
    void handlesRtdbUnauthorizedWithSilentRefreshAndDoubleFailure() throws AuthException, SyncException {
        signInValidUser();
        tokenResponse.set(new StubResponse(200,
                "{\"user_id\":\"uid-1\",\"id_token\":\"id-refreshed\",\"refresh_token\":\"ref-2\",\"expires_in\":\"3600\"}"));

        AtomicInteger calls = new AtomicInteger();
        rtdbHandler.set((method, query) -> calls.incrementAndGet() == 1 ? new StubResponse(401, "Unauthorized")
                : new StubResponse(200, "\"recovered\""));

        String recovered = client.getRtdb("users/uid-1/decksIndex");
        assertEquals("\"recovered\"", recovered);
        assertEquals(2, calls.get());
        assertEquals("auth=id-refreshed", lastRtdbQuery.get());

        rtdbHandler.set((method, query) -> new StubResponse(401, "Unauthorized"));
        AuthException expired = assertThrows(AuthException.class, () -> client.getRtdb("users/uid-1/decksIndex"));
        assertEquals(ErrorCode.AUTH_SESSION_EXPIRED, expired.getErrorCode());
        assertNull(client.getUid());
    }

    /**
     * Verifies RTDB error translation for missing sessions, 4xx/5xx responses,
     * offline refresh failures, and unreachable endpoints.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: Translates RTDB HTTP errors and unreachable server failures")
    void translatesRtdbAndNetworkFailures() throws AuthException {
        assertEquals(ErrorCode.AUTH_SESSION_EXPIRED,
                assertThrows(AuthException.class, () -> client.getRtdb("users/u1/decksIndex")).getErrorCode());

        signInValidUser();
        rtdbHandler.set((method, query) -> new StubResponse(403, "Forbidden"));
        assertEquals(ErrorCode.SYNC_FAILED,
                assertThrows(SyncException.class, () -> client.getRtdb("users/uid-1/decksIndex")).getErrorCode());

        rtdbHandler.set((method, query) -> new StubResponse(503, "Unavailable"));
        assertEquals(ErrorCode.NETWORK_UNAVAILABLE,
                assertThrows(SyncException.class, () -> client.getRtdb("users/uid-1/decksIndex")).getErrorCode());

        client.loadOfflineSession("uid-1", "ref-1");
        tokenResponse.set(new StubResponse(503, "Unavailable"));
        assertEquals(ErrorCode.NETWORK_UNAVAILABLE,
                assertThrows(SyncException.class, () -> client.getRtdb("users/uid-1/decksIndex")).getErrorCode());

        tokenResponse.set(new StubResponse(400, "{\"error\":{\"code\":400,\"message\":\"INVALID_REFRESH_TOKEN\"}}"));
        assertEquals(ErrorCode.AUTH_SESSION_EXPIRED,
                assertThrows(AuthException.class, () -> client.getRtdb("users/uid-1/decksIndex")).getErrorCode());
        assertNull(client.getUid());

        // Stop loopback server to exercise genuine IOException handling
        server.stop(0);
        serverStopped = true;
        assertEquals(ErrorCode.NETWORK_UNAVAILABLE,
                assertThrows(AuthException.class, () -> client.signIn("a@b.it", "secret123")).getErrorCode());
    }

    private void signInValidUser() throws AuthException {
        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-1\",\"idToken\":\"id-1\",\"refreshToken\":\"ref-1\",\"expiresIn\":\"3600\"}"));
        client.signIn("user@example.com", "secret123");
    }

    private static void sendResponse(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private record StubResponse(int status, String body) {
    }

    @FunctionalInterface
    private interface RtdbHandler {
        StubResponse handle(String method, String query);
    }
}
