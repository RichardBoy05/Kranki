package it.unibg.kranki.db.firebase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.RemoteDeckEntry;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.types.AppLanguage;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;
import it.unibg.kranki.db.config.FirebaseConfig;
import it.unibg.kranki.db.config.LocalConfig;

/**
 * Unit tests for {@link FirebaseRemoteSyncGateway} backed by an in-memory
 * loopback RTDB stub server.
 *
 * <p>
 * Requirements: REQ-02, REQ-20, REQ-21, REQ-22.
 * </p>
 */
class FirebaseRemoteSyncGatewayTest {
    private static final String UID = "uid-sync";
    private static final Instant T1 = Instant.parse("2026-04-15T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-04-15T12:00:00Z");

    @TempDir
    Path tempDir;

    private HttpServer server;
    private final Map<String, String> rtdbStore = new LinkedHashMap<>();
    private FirebaseRemoteSyncGateway gateway;

    @BeforeEach
    void setUp() throws IOException, AuthException {
        rtdbStore.clear();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/auth", exchange -> {
            exchange.getRequestBody().readAllBytes();
            sendJson(exchange, 200, "{\"localId\":\"" + UID
                    + "\",\"idToken\":\"id-1\",\"refreshToken\":\"ref-1\",\"expiresIn\":\"3600\"}");
        });
        server.createContext("/rtdb", this::handleRtdbExchange);
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        FirebaseConfig config = new FirebaseConfig("test-key", baseUrl + "/rtdb", baseUrl + "/auth",
                baseUrl + "/token");
        LocalConfig localConfig = new LocalConfig(tempDir, UID);
        FirebaseRestClient restClient = new FirebaseRestClient(config);
        restClient.signIn("sync@example.com", "secret123");
        gateway = new FirebaseRemoteSyncGateway(restClient, localConfig);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    /**
     * Verifies pushing a deck writes both the deck payload and its remote index
     * entry, and pulling retrieves the reconstructed deck or empty when absent.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Pushes and pulls decks and updates remote deck index")
    void pushesAndPullsDeckAndUpdatesRemoteIndex() throws ValidationException, SyncException, AuthException {
        assertTrue(gateway.fetchRemoteIndex().isEmpty());
        assertTrue(gateway.pullDeck("deck-1").isEmpty());

        Flashcard card = Flashcard.restore("c1", "Question", "Answer", ReviewProgress.initial(), CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.GREEN, Set.of("tag1"), null);
        Deck deck = Deck.restore("deck-1", "Databases", List.of(card), T1, null, null, false, 20, 0, null);

        gateway.pushDeck(deck);

        List<RemoteDeckEntry> index = gateway.fetchRemoteIndex();
        assertEquals(1, index.size());
        assertEquals(new RemoteDeckEntry("deck-1", "Databases", T1, false), index.getFirst());

        Optional<Deck> pulled = gateway.pullDeck("deck-1");
        assertTrue(pulled.isPresent());
        assertEquals("Databases", pulled.get().getName());
        assertEquals("Answer", pulled.get().getCardOrThrow("c1").getBack());
    }

    /**
     * Verifies pushing a deck deletion deletes the deck node and records a deletion
     * tombstone in the remote deck index.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Deletes remote deck node and records tombstone in remote index")
    void pushesDeckDeletionAndRecordsRemoteTombstone() throws ValidationException, SyncException, AuthException {
        Deck deck = Deck.restore("deck-del", "Temporary", List.of(), T1, null, null, false, 20, 0, null);
        gateway.pushDeck(deck);

        gateway.pushDeckDeletion("deck-del", T2);

        assertTrue(gateway.pullDeck("deck-del").isEmpty());
        List<RemoteDeckEntry> index = gateway.fetchRemoteIndex();
        assertEquals(1, index.size());
        assertEquals(new RemoteDeckEntry("deck-del", "", T2, true), index.getFirst());
    }

    /**
     * Verifies pushing and pulling global {@link UserPreferences}, including empty
     * remote responses when preferences have never been saved.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20: Pushes and pulls remote user preferences")
    void pushesAndPullsPreferences() throws SyncException, AuthException {
        assertTrue(gateway.pullPreferences().isEmpty());

        UserPreferences custom = new UserPreferences(LocalTime.of(3, 30), AppLanguage.EN, true);
        gateway.pushPreferences(custom);

        assertEquals(Optional.of(custom), gateway.pullPreferences());
    }

    /**
     * Verifies pushing, pulling, and deleting empty monthly statistics partitions
     * on remote RTDB.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: Pushes, pulls, and removes empty remote stats partitions")
    void pushesPullsAndDeletesMonthlyStatsPartitions() throws SyncException, AuthException {
        assertTrue(gateway.pullAllStats().isEmpty());

        YearMonth april = YearMonth.of(2026, 4);
        LocalDate day = LocalDate.of(2026, 4, 15);
        DailyStats stats = new DailyStats(1, 2, 3, 4, 50_000L, true);

        gateway.pushStatsPartition(april, Map.of(day, stats));

        Map<YearMonth, Map<LocalDate, DailyStats>> pulled = gateway.pullAllStats();
        assertEquals(1, pulled.size());
        assertEquals(stats, pulled.get(april).get(day));

        gateway.pushStatsPartition(april, Map.of());
        assertFalse(rtdbStore.containsKey("users/" + UID + "/stats/2026-04"));
        assertTrue(gateway.pullAllStats().isEmpty());
    }

    /**
     * Verifies that invalid deck identifiers are rejected and corrupted remote JSON
     * payloads are translated into {@link SyncException} with
     * {@link ErrorCode#SYNC_FAILED}.
     *
     * <p>
     * Requirements: REQ-02, REQ-20, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20, REQ-21: Rejects invalid deck IDs and corrupted remote JSON payloads")
    void rejectsInvalidDeckIdsAndCorruptedRemoteJson() {
        assertThrows(IllegalArgumentException.class, () -> gateway.pullDeck(" "));
        assertThrows(IllegalArgumentException.class, () -> gateway.pullDeck("../escape"));
        assertThrows(IllegalArgumentException.class, () -> gateway.pushDeckDeletion("a/b", T1));

        rtdbStore.put("users/" + UID + "/decksIndex", "{corrupted");
        assertEquals(ErrorCode.SYNC_FAILED,
                assertThrows(SyncException.class, gateway::fetchRemoteIndex).getErrorCode());

        rtdbStore.put("users/" + UID + "/decks/d1", "{corrupted");
        assertEquals(ErrorCode.SYNC_FAILED,
                assertThrows(SyncException.class, () -> gateway.pullDeck("d1")).getErrorCode());

        rtdbStore.put("users/" + UID + "/meta/preferences", "{corrupted");
        assertEquals(ErrorCode.SYNC_FAILED, assertThrows(SyncException.class, gateway::pullPreferences).getErrorCode());

        rtdbStore.put("users/" + UID + "/stats", "{corrupted");
        assertEquals(ErrorCode.SYNC_FAILED, assertThrows(SyncException.class, gateway::pullAllStats).getErrorCode());
    }

    private void handleRtdbExchange(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String node = path.substring("/rtdb/".length(), path.length() - ".json".length());
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

        switch (exchange.getRequestMethod()) {
        case "PUT" -> {
            rtdbStore.put(node, body);
            sendJson(exchange, 200, body);
        }
        case "DELETE" -> {
            rtdbStore.remove(node);
            sendJson(exchange, 200, "null");
        }
        case "GET" -> sendJson(exchange, 200, resolveRtdbNode(node));
        default -> sendJson(exchange, 405, "\"Method Not Allowed\"");
        }
    }

    private String resolveRtdbNode(String node) {
        if (rtdbStore.containsKey(node)) {
            return rtdbStore.get(node);
        }
        String prefix = node + "/";
        StringJoiner joiner = new StringJoiner(",", "{", "}");
        boolean foundChild = false;
        for (Map.Entry<String, String> entry : rtdbStore.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                String childKey = entry.getKey().substring(prefix.length());
                if (!childKey.contains("/")) {
                    joiner.add("\"" + childKey + "\":" + entry.getValue());
                    foundChild = true;
                }
            }
        }
        return foundChild ? joiner.toString() : "null";
    }

    private static void sendJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
