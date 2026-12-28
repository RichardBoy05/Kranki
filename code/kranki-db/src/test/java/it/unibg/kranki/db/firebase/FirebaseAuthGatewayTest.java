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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.db.config.FirebaseConfig;
import it.unibg.kranki.db.config.LocalConfig;

/**
 * Unit tests for {@link FirebaseAuthGateway}.
 *
 * <p>
 * Requirements: REQ-01.
 * </p>
 */
class FirebaseAuthGatewayTest {
    @TempDir
    Path tempDir;

    private HttpServer server;
    private FirebaseConfig firebaseConfig;
    private LocalConfig localConfig;
    private FirebaseRestClient restClient;
    private FirebaseAuthGateway gateway;

    private final AtomicReference<StubResponse> authResponse = new AtomicReference<>();
    private final AtomicReference<StubResponse> tokenResponse = new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/auth", exchange -> {
            exchange.getRequestBody().readAllBytes();
            StubResponse resp = authResponse.get();
            sendResponse(exchange, resp.status(), resp.body());
        });
        server.createContext("/token", exchange -> {
            exchange.getRequestBody().readAllBytes();
            StubResponse resp = tokenResponse.get();
            sendResponse(exchange, resp.status(), resp.body());
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        firebaseConfig = new FirebaseConfig("test-key", baseUrl + "/rtdb", baseUrl + "/auth", baseUrl + "/token");
        localConfig = new LocalConfig(tempDir);
        restClient = new FirebaseRestClient(firebaseConfig);
        gateway = new FirebaseAuthGateway(restClient, localConfig);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    /**
     * Verifies that registration and login persist {@code session.json} and set the
     * active user ID in {@link LocalConfig}.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Persists session file and activates UID on register and login")
    void persistsSessionAndActivatesUidOnRegisterAndLogin() throws AuthException, IOException {
        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-reg\",\"idToken\":\"id-1\",\"refreshToken\":\"ref-1\",\"expiresIn\":\"3600\"}"));

        gateway.register("  alice@example.com  ", "secret123");

        assertEquals("uid-reg", localConfig.getActiveUid());
        assertTrue(Files.exists(localConfig.getSessionFile()));
        String persistedReg = Files.readString(localConfig.getSessionFile(), StandardCharsets.UTF_8);
        assertTrue(persistedReg.contains("alice@example.com"));
        assertTrue(persistedReg.contains("uid-reg"));

        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-log\",\"idToken\":\"id-2\",\"refreshToken\":\"ref-2\",\"expiresIn\":\"3600\"}"));

        gateway.login("bob@example.com", "secret123");
        assertEquals("uid-log", localConfig.getActiveUid());
        assertTrue(Files.readString(localConfig.getSessionFile(), StandardCharsets.UTF_8).contains("bob@example.com"));
    }

    /**
     * Verifies that restoring a persisted session refreshes tokens online, updates
     * the rotated refresh token on disk, and activates the user's UID.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Restores online session and persists rotated refresh token")
    void restoresSessionOnlineAndRotatesRefreshToken() throws AuthException, IOException {
        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-1\",\"idToken\":\"id-1\",\"refreshToken\":\"ref-old\",\"expiresIn\":\"3600\"}"));
        gateway.login("alice@example.com", "secret123");

        tokenResponse.set(new StubResponse(200,
                "{\"user_id\":\"uid-1\",\"id_token\":\"id-new\",\"refresh_token\":\"ref-rotated\",\"expires_in\":\"3600\"}"));

        LocalConfig freshLocal = new LocalConfig(tempDir);
        FirebaseRestClient freshClient = new FirebaseRestClient(firebaseConfig);
        FirebaseAuthGateway freshGateway = new FirebaseAuthGateway(freshClient, freshLocal);

        Optional<String> restored = freshGateway.restoreSession();

        assertEquals(Optional.of("alice@example.com"), restored);
        assertEquals("uid-1", freshLocal.getActiveUid());
        assertTrue(freshClient.hasValidIdToken());
        assertTrue(Files.readString(freshLocal.getSessionFile(), StandardCharsets.UTF_8).contains("ref-rotated"));
    }

    /**
     * Verifies that session restoration falls back to offline mode when the network
     * is unavailable, preserving {@code session.json} and activating the user's
     * local UID.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Falls back to offline session when network is unavailable during restore")
    void fallsBackToOfflineSessionWhenNetworkUnavailable() throws AuthException {
        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-off\",\"idToken\":\"id-1\",\"refreshToken\":\"ref-1\",\"expiresIn\":\"3600\"}"));
        gateway.login("offline@example.com", "secret123");

        tokenResponse.set(new StubResponse(503, "Service Unavailable"));

        LocalConfig freshLocal = new LocalConfig(tempDir);
        FirebaseRestClient freshClient = new FirebaseRestClient(firebaseConfig);
        FirebaseAuthGateway freshGateway = new FirebaseAuthGateway(freshClient, freshLocal);

        Optional<String> restored = freshGateway.restoreSession();

        assertEquals(Optional.of("offline@example.com"), restored);
        assertEquals("uid-off", freshLocal.getActiveUid());
        assertEquals("uid-off", freshClient.getUid());
        assertFalse(freshClient.hasValidIdToken());
        assertTrue(Files.exists(freshLocal.getSessionFile()));
    }

    /**
     * Verifies that missing, corrupted, incomplete, or remotely revoked session
     * files return empty and remove invalid {@code session.json} files cleanly.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Clears missing, corrupted, incomplete, or revoked session files on restore")
    void clearsCorruptedIncompleteOrRevokedSessionsOnRestore() throws IOException, AuthException {
        assertTrue(gateway.restoreSession().isEmpty());

        Files.writeString(localConfig.getSessionFile(), "{corrupted", StandardCharsets.UTF_8);
        assertTrue(gateway.restoreSession().isEmpty());
        assertFalse(Files.exists(localConfig.getSessionFile()));

        Files.writeString(localConfig.getSessionFile(), "{\"uid\":\"u1\",\"email\":\"\"}", StandardCharsets.UTF_8);
        assertTrue(gateway.restoreSession().isEmpty());
        assertFalse(Files.exists(localConfig.getSessionFile()));

        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-rev\",\"idToken\":\"id-1\",\"refreshToken\":\"ref-rev\",\"expiresIn\":\"3600\"}"));
        gateway.login("revoked@example.com", "secret123");

        tokenResponse.set(new StubResponse(400, "{\"error\":{\"code\":400,\"message\":\"INVALID_REFRESH_TOKEN\"}}"));
        assertTrue(gateway.restoreSession().isEmpty());
        assertFalse(Files.exists(localConfig.getSessionFile()));
        assertThrows(IllegalStateException.class, localConfig::getActiveUid);
    }

    /**
     * Verifies that logging out clears in-memory tokens, removes the active UID,
     * and deletes {@code session.json}.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Clears tokens, active UID, and session file on logout")
    void clearsSessionStateOnLogout() throws AuthException {
        authResponse.set(new StubResponse(200,
                "{\"localId\":\"uid-1\",\"idToken\":\"id-1\",\"refreshToken\":\"ref-1\",\"expiresIn\":\"3600\"}"));
        gateway.login("alice@example.com", "secret123");

        gateway.logout();

        assertNull(restClient.getUid());
        assertFalse(Files.exists(localConfig.getSessionFile()));
        assertThrows(IllegalStateException.class, localConfig::getActiveUid);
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
}
