package it.unibg.kranki.db.serialization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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

/**
 * Unit tests for {@link JsonCodec} and its internal JSON payload schemas.
 *
 * <p>
 * Requirements: REQ-02, REQ-04, REQ-11, REQ-14, REQ-17, REQ-19, REQ-20, REQ-21,
 * REQ-22.
 * </p>
 */
public class JsonCodecTest {
    private static final Instant UPDATED_AT = Instant.parse("2026-04-15T10:30:00Z");
    private static final Instant SYNCED_AT = Instant.parse("2026-04-15T10:00:00Z");
    private static final LocalDate STUDY_DATE = LocalDate.of(2026, 4, 15);
    private static final YearMonth APRIL_2026 = YearMonth.of(2026, 4);

    /**
     * Verifies full JSON round-trip of a {@link Deck} including REQ-19 settings,
     * exam deadline, synchronization timestamps, and BASIC/REVERSED flashcards with
     * progress, flags, statuses, buried date, tags, and twin links.
     *
     * <p>
     * Requirements: REQ-02, REQ-04, REQ-11, REQ-14, REQ-17, REQ-19.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-04, REQ-11, REQ-14, REQ-17, REQ-19: Round-trips full deck with all card types and metadata")
    void roundTripsFullDeckAndFlashcards() throws ValidationException {
        ReviewProgress scheduled = new ReviewProgress(3, 12, 2.35, LocalDate.of(2026, 4, 27), 1);
        Flashcard newBasic = Flashcard.restore("card-1", "Front 1", "", ReviewProgress.initial(), CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
        Flashcard buriedBasic = Flashcard.restore("card-2", "Front 2", "Back 2", scheduled, CardType.BASIC,
                CardStatus.BURIED, STUDY_DATE, CardFlag.RED, Set.of("exam", "hard"), null);
        Flashcard revA = Flashcard.restore("card-3a", "Ciao", "Hello", ReviewProgress.initial(), CardType.REVERSED,
                CardStatus.SUSPENDED, null, CardFlag.BLUE, Set.of("vocab"), "card-3b");
        Flashcard revB = Flashcard.restore("card-3b", "Hello", "Ciao", scheduled, CardType.REVERSED, CardStatus.ACTIVE,
                null, CardFlag.GREEN, Set.of("vocab"), "card-3a");

        Deck original = Deck.restore("deck-1", "Software Engineering", List.of(newBasic, buriedBasic, revA, revB),
                UPDATED_AT, SYNCED_AT, LocalDate.of(2026, 6, 20), true, 15, 3, STUDY_DATE);

        String json = JsonCodec.toJson(original);
        Deck restored = JsonCodec.deckFromJson(json);

        assertEquals("deck-1", restored.getId());
        assertEquals("Software Engineering", restored.getName());
        assertEquals(UPDATED_AT, restored.getUpdatedAt());
        assertEquals(Optional.of(SYNCED_AT), restored.getLastSyncedAt());
        assertEquals(Optional.of(LocalDate.of(2026, 6, 20)), restored.getExamDeadline());
        assertTrue(restored.isArchived());
        assertEquals(Optional.of(15), restored.getDailyNewCardsLimit());
        assertEquals(3, restored.getPersistedNewCardsStudiedToday());
        assertEquals(Optional.of(STUDY_DATE), restored.getNewCardsCounterDate());
        assertEquals(4, restored.getTotalCardCount());

        Flashcard restoredNew = restored.getCardOrThrow("card-1");
        assertTrue(restoredNew.isNew());
        assertEquals("", restoredNew.getBack());
        assertTrue(restoredNew.getTags().isEmpty());

        Flashcard restoredBuried = restored.getCardOrThrow("card-2");
        assertEquals(scheduled, restoredBuried.getProgress());
        assertEquals(CardStatus.BURIED, restoredBuried.getStatus());
        assertEquals(Optional.of(STUDY_DATE), restoredBuried.getBuriedLogicalDate());
        assertEquals(CardFlag.RED, restoredBuried.getFlag());
        assertEquals(Set.of("exam", "hard"), restoredBuried.getTags());

        Flashcard restoredRevA = restored.getCardOrThrow("card-3a");
        assertEquals(CardType.REVERSED, restoredRevA.getType());
        assertEquals(CardStatus.SUSPENDED, restoredRevA.getStatus());
        assertEquals(Optional.of("card-3b"), restoredRevA.getLinkedCardId());
    }

    /**
     * Verifies that omitted empty collections from Firebase RTDB (missing
     * {@code cards} map or {@code tags} array) deserialize cleanly into empty
     * collections.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Handles Firebase-omitted empty cards map and empty tags set")
    void handlesOmittedEmptyCollectionsFromFirebaseJson() throws ValidationException {
        String emptyDeckJson = """
                {
                  "id": "deck-empty",
                  "name": "Empty Deck",
                  "updatedAt": "2026-04-15T10:30:00Z"
                }
                """;
        Deck emptyDeck = JsonCodec.deckFromJson(emptyDeckJson);
        assertEquals("Empty Deck", emptyDeck.getName());
        assertEquals(0, emptyDeck.getTotalCardCount());
        assertFalse(emptyDeck.isArchived());

        String cardWithoutTagsJson = """
                {
                  "id": "deck-notags",
                  "name": "No Tags",
                  "updatedAt": "2026-04-15T10:30:00Z",
                  "cards": {
                    "c1": {
                      "id": "c1",
                      "front": "Question",
                      "back": "Answer",
                      "type": "BASIC",
                      "status": "ACTIVE",
                      "flag": "NONE",
                      "progress": {
                        "repetitions": 0,
                        "intervalDays": 0,
                        "easeFactor": 2.5,
                        "lapses": 0
                      }
                    }
                  }
                }
                """;
        Deck withCard = JsonCodec.deckFromJson(cardWithoutTagsJson);
        assertTrue(withCard.getCardOrThrow("c1").getTags().isEmpty());
    }

    /**
     * Verifies that blank, malformed, incomplete, or domain-invalid deck JSON
     * inputs are rejected with {@link IllegalArgumentException}.
     *
     * <p>
     * Requirements: REQ-02, REQ-04.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-04: Rejects blank, malformed, and invalid deck JSON")
    void rejectsMalformedOrInvalidDeckJson() {
        String missingUpdatedAt = """
                {"id": "d1", "name": "Deck"}
                """;
        String nullCardEntry = """
                {"id": "d1", "name": "Deck", "updatedAt": "2026-04-15T10:30:00Z", "cards": {"c1": null}}
                """;
        String missingProgress = """
                {
                  "id": "d1",
                  "name": "Deck",
                  "updatedAt": "2026-04-15T10:30:00Z",
                  "cards": {
                    "c1": {"id": "c1", "front": "Q", "back": "A", "type": "BASIC", "status": "ACTIVE", "flag": "NONE"}
                  }
                }
                """;
        String blankCardFront = """
                {
                  "id": "d1",
                  "name": "Deck",
                  "updatedAt": "2026-04-15T10:30:00Z",
                  "cards": {
                    "c1": {
                      "id": "c1", "front": "  ", "back": "A", "type": "BASIC", "status": "ACTIVE", "flag": "NONE",
                      "progress": {"repetitions": 0, "intervalDays": 0, "easeFactor": 2.5, "lapses": 0}
                    }
                  }
                }
                """;

        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckFromJson(null));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckFromJson("  "));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckFromJson("null"));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckFromJson("{not-json"));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckFromJson(missingUpdatedAt));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckFromJson(nullCardEntry));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckFromJson(missingProgress));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckFromJson(blankCardFront));
    }

    /**
     * Verifies JSON round-trip of {@link UserPreferences} and rejection of
     * incomplete or malformed preference payloads.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20: Round-trips user preferences and rejects malformed JSON")
    void roundTripsUserPreferencesAndRejectsInvalidJson() {
        UserPreferences original = new UserPreferences(LocalTime.of(5, 30), AppLanguage.EN, true);

        String json = JsonCodec.toJson(original);
        UserPreferences restored = JsonCodec.preferencesFromJson(json);

        assertEquals(original, restored);
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.preferencesFromJson(""));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.preferencesFromJson("{broken"));
        assertThrows(IllegalArgumentException.class,
                () -> JsonCodec.preferencesFromJson("{\"autoBuryNewCards\": true}"));
    }

    /**
     * Verifies serialization and deserialization of remote deck index maps
     * (including tombstones), single index entries, empty/null RTDB responses, and
     * malformed index payloads.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Round-trips deck index entries and handles empty or invalid index JSON")
    void roundTripsDeckIndexAndHandlesEmptyOrInvalidJson() {
        RemoteDeckEntry active = new RemoteDeckEntry("deck-1", "Algorithms", UPDATED_AT, false);
        RemoteDeckEntry tombstone = new RemoteDeckEntry("deck-2", null, SYNCED_AT, true);

        String singleJson = JsonCodec.toJson(active);
        assertTrue(singleJson.contains("Algorithms"));
        assertTrue(singleJson.contains(UPDATED_AT.toString()));

        String indexJson = JsonCodec.deckIndexToJson(List.of(active, tombstone));
        List<RemoteDeckEntry> restored = JsonCodec.deckIndexFromJson(indexJson);

        assertEquals(List.of(active, tombstone), restored);
        assertTrue(JsonCodec.deckIndexFromJson(null).isEmpty());
        assertTrue(JsonCodec.deckIndexFromJson("   ").isEmpty());
        assertTrue(JsonCodec.deckIndexFromJson("null").isEmpty());
        assertTrue(JsonCodec.deckIndexFromJson("{}").isEmpty());

        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckIndexFromJson("{bad"));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.deckIndexFromJson("{\"deck-1\": null}"));
        assertThrows(IllegalArgumentException.class,
                () -> JsonCodec.deckIndexFromJson("{\"deck-1\": {\"name\": \"A\", \"deleted\": false}}"));
    }

    /**
     * Verifies monthly statistics partition round-trip, omission of empty daily
     * entries, chronological ordering, and empty/null response handling.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: Round-trips monthly stats partition and skips empty days")
    void roundTripsMonthlyStatsPartition() {
        LocalDate day1 = LocalDate.of(2026, 4, 2);
        LocalDate day2 = LocalDate.of(2026, 4, 15);
        LocalDate emptyDay = LocalDate.of(2026, 4, 10);
        DailyStats stats1 = new DailyStats(1, 2, 5, 3, 45_000L, true);
        DailyStats stats2 = new DailyStats(0, 1, 2, 0, 12_000L, false);

        Map<LocalDate, DailyStats> input = new LinkedHashMap<>();
        input.put(day2, stats2);
        input.put(emptyDay, DailyStats.empty());
        input.put(day1, stats1);

        String json = JsonCodec.statsPartitionToJson(APRIL_2026, input);
        Map<LocalDate, DailyStats> restored = JsonCodec.statsPartitionFromJson(APRIL_2026, json);

        assertEquals(List.of(day1, day2), List.copyOf(restored.keySet()));
        assertEquals(stats1, restored.get(day1));
        assertEquals(stats2, restored.get(day2));
        assertTrue(JsonCodec.statsPartitionFromJson(APRIL_2026, null).isEmpty());
        assertTrue(JsonCodec.statsPartitionFromJson(APRIL_2026, "null").isEmpty());
        assertTrue(JsonCodec.statsPartitionFromJson(APRIL_2026, "{}").isEmpty());
    }

    /**
     * Verifies that monthly statistics serialization and deserialization reject
     * cross-month dates, malformed JSON, invalid date keys, and null entries.
     *
     * <p>
     * Requirements: REQ-02, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21: Rejects cross-month dates and malformed stats partition JSON")
    void rejectsInvalidStatsPartitionData() {
        DailyStats sample = new DailyStats(0, 0, 1, 0, 5_000L, false);
        Map<LocalDate, DailyStats> wrongMonthMap = Map.of(LocalDate.of(2026, 5, 1), sample);

        assertThrows(IllegalArgumentException.class, () -> JsonCodec.statsPartitionToJson(APRIL_2026, wrongMonthMap));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.statsPartitionFromJson(APRIL_2026, "{malformed"));
        assertThrows(IllegalArgumentException.class,
                () -> JsonCodec.statsPartitionFromJson(APRIL_2026, "{\"not-a-date\": {}}"));
        assertThrows(IllegalArgumentException.class,
                () -> JsonCodec.statsPartitionFromJson(APRIL_2026, "{\"   \": {}}"));
        assertThrows(IllegalArgumentException.class,
                () -> JsonCodec.statsPartitionFromJson(APRIL_2026, "{\"2026-04-01\": null}"));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.statsPartitionFromJson(APRIL_2026,
                "{\"2026-05-01\": {\"againCount\":0,\"hardCount\":0,\"goodCount\":1,\"easyCount\":0,\"studyTimeMillis\":1000,\"streakQualified\":false}}"));
    }

    /**
     * Verifies full multi-month remote statistics tree deserialization, omission of
     * empty months, and rejection of invalid month keys or mismatched dates.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: Deserializes full remote stats tree and rejects invalid months")
    void deserializesAllRemoteStatsAndRejectsInvalidMonths() {
        String remoteTree = """
                {
                  "2026-02": {},
                  "2026-04": {
                    "2026-04-15": {
                      "againCount": 0, "hardCount": 1, "goodCount": 4, "easyCount": 2,
                      "studyTimeMillis": 60000, "streakQualified": true
                    }
                  },
                  "2026-03": {
                    "2026-03-31": {
                      "againCount": 2, "hardCount": 0, "goodCount": 1, "easyCount": 0,
                      "studyTimeMillis": 15000, "streakQualified": false
                    }
                  }
                }
                """;

        Map<YearMonth, Map<LocalDate, DailyStats>> allStats = JsonCodec.allStatsFromJson(remoteTree);

        assertEquals(List.of(YearMonth.of(2026, 3), APRIL_2026), List.copyOf(allStats.keySet()));
        assertEquals(new DailyStats(2, 0, 1, 0, 15_000L, false),
                allStats.get(YearMonth.of(2026, 3)).get(LocalDate.of(2026, 3, 31)));
        assertEquals(new DailyStats(0, 1, 4, 2, 60_000L, true),
                allStats.get(APRIL_2026).get(LocalDate.of(2026, 4, 15)));

        assertTrue(JsonCodec.allStatsFromJson(null).isEmpty());
        assertTrue(JsonCodec.allStatsFromJson("null").isEmpty());
        assertTrue(JsonCodec.allStatsFromJson("{}").isEmpty());

        assertThrows(IllegalArgumentException.class, () -> JsonCodec.allStatsFromJson("{bad"));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.allStatsFromJson("{\"2026-13\": {}}"));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.allStatsFromJson("{\" \": {}}"));
    }
}
