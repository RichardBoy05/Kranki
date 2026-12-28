package it.unibg.kranki.db.serialization;

import java.io.IOException;
import java.lang.reflect.Type;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.TypeAdapter;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.RemoteDeckEntry;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.model.UserPreferences;

/**
 * Stateless JSON serializer and deserializer converting between domain models
 * and internal serialization payloads.
 *
 * <p>
 * Requirements: REQ-02, REQ-03, REQ-04, REQ-20, REQ-21, REQ-22.
 * </p>
 */
public final class JsonCodec {
    private static final Gson GSON = createGson();
    private static final Type DECK_INDEX_MAP_TYPE = new TypeToken<Map<String, DeckIndexEntryPayload>>() {
    }.getType();
    private static final Type STATS_PARTITION_MAP_TYPE = new TypeToken<Map<String, DailyStatsPayload>>() {
    }.getType();
    private static final Type ALL_STATS_MAP_TYPE = new TypeToken<Map<String, Map<String, DailyStatsPayload>>>() {
    }.getType();

    private JsonCodec() {
        // Utility class: prevent instantiation
    }

    /**
     * Serializes a {@link Deck} (and all its flashcards) into a JSON string.
     *
     * <p>
     * Requirements: REQ-02, REQ-03, REQ-04.
     * </p>
     *
     * @param deck the deck to serialize (must not be {@code null})
     * @return formatted JSON representation of the deck
     */
    public static String toJson(Deck deck) {
        Objects.requireNonNull(deck, "deck must not be null");
        Map<String, CardPayload> cardMap = new LinkedHashMap<>();
        for (Flashcard card : deck.getCards()) {
            cardMap.put(card.getId(), toCardPayload(card));
        }
        DeckPayload payload = new DeckPayload(deck.getId(), deck.getName(), deck.getUpdatedAt(),
                deck.getLastSyncedAt().orElse(null), deck.getExamDeadline().orElse(null), deck.isArchived(),
                deck.getDailyNewCardsLimit().orElse(null), deck.getPersistedNewCardsStudiedToday(),
                deck.getNewCardsCounterDate().orElse(null), cardMap);
        return GSON.toJson(payload);
    }

    /**
     * Deserializes a {@link Deck} from its JSON representation.
     *
     * <p>
     * Requirements: REQ-02, REQ-03, REQ-04.
     * </p>
     *
     * @param json the JSON string representing a deck
     * @return the reconstructed {@link Deck}
     * @throws IllegalArgumentException if the JSON is blank, malformed, or violates
     *                                  domain invariants
     */
    public static Deck deckFromJson(String json) {
        DeckPayload payload = parsePayload(json, DeckPayload.class, "deck");
        List<Flashcard> cards = new ArrayList<>(payload.cards().size());
        for (CardPayload cardPayload : payload.cards().values()) {
            cards.add(fromCardPayload(cardPayload));
        }
        try {
            return Deck.restore(payload.id(), payload.name(), cards, payload.updatedAt(), payload.lastSyncedAt(),
                    payload.examDeadline(), payload.archived(), payload.dailyNewCardsLimit(),
                    payload.newCardsStudiedToday(), payload.newCardsCounterDate());
        } catch (ValidationException | NullPointerException e) {
            throw new IllegalArgumentException("Invalid deck data in JSON", e);
        }
    }

    /**
     * Serializes {@link UserPreferences} into a JSON string.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @param preferences the user preferences to serialize (must not be
     *                    {@code null})
     * @return formatted JSON representation of the preferences
     */
    public static String toJson(UserPreferences preferences) {
        Objects.requireNonNull(preferences, "preferences must not be null");
        MetaPayload payload = new MetaPayload(preferences.getRolloverTime(), preferences.getLanguage(),
                preferences.isAutoBuryNewCards());
        return GSON.toJson(payload);
    }

    /**
     * Deserializes {@link UserPreferences} from its JSON representation.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @param json the JSON string representing user preferences
     * @return the reconstructed {@link UserPreferences}
     * @throws IllegalArgumentException if the JSON is blank, malformed, or missing
     *                                  required fields
     */
    public static UserPreferences preferencesFromJson(String json) {
        MetaPayload payload = parsePayload(json, MetaPayload.class, "preferences");
        try {
            return new UserPreferences(payload.rolloverTime(), payload.language(), payload.autoBuryNewCards());
        } catch (NullPointerException e) {
            throw new IllegalArgumentException("Incomplete preferences data in JSON", e);
        }
    }

    /**
     * Serializes a single {@link RemoteDeckEntry} for a {@code decksIndex/{deckId}}
     * node.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param entry the index entry to serialize (must not be {@code null})
     * @return JSON representation of the index entry
     */
    public static String toJson(RemoteDeckEntry entry) {
        Objects.requireNonNull(entry, "entry must not be null");
        DeckIndexEntryPayload payload = new DeckIndexEntryPayload(entry.name(), entry.updatedAt(), entry.deleted());
        return GSON.toJson(payload);
    }

    /**
     * Serializes a collection of {@link RemoteDeckEntry} items into a
     * {@code decksIndex} JSON map.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param entries the index entries to serialize (must not be {@code null})
     * @return formatted JSON map keyed by deck ID
     */
    public static String deckIndexToJson(Collection<RemoteDeckEntry> entries) {
        Objects.requireNonNull(entries, "entries must not be null");
        Map<String, DeckIndexEntryPayload> map = new LinkedHashMap<>();
        for (RemoteDeckEntry entry : entries) {
            Objects.requireNonNull(entry, "entry must not be null");
            map.put(entry.deckId(), new DeckIndexEntryPayload(entry.name(), entry.updatedAt(), entry.deleted()));
        }
        return GSON.toJson(map);
    }

    /**
     * Deserializes a {@code decksIndex} JSON map into a list of
     * {@link RemoteDeckEntry} objects. Returns an empty list when the JSON is
     * {@code null}, blank, or {@code "null"}.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param json the JSON string representing the deck index map
     * @return immutable list of {@link RemoteDeckEntry} items
     * @throws IllegalArgumentException if the JSON is malformed or contains invalid
     *                                  entries
     */
    public static List<RemoteDeckEntry> deckIndexFromJson(String json) {
        if (json == null || json.isBlank() || "null".equals(json.trim())) {
            return List.of();
        }
        Map<String, DeckIndexEntryPayload> rawMap;
        try {
            rawMap = GSON.fromJson(json, DECK_INDEX_MAP_TYPE);
        } catch (JsonParseException | IllegalStateException | DateTimeParseException e) {
            throw new IllegalArgumentException("Malformed deck index JSON", e);
        }
        if (rawMap == null || rawMap.isEmpty()) {
            return List.of();
        }
        List<RemoteDeckEntry> result = new ArrayList<>(rawMap.size());
        for (Map.Entry<String, DeckIndexEntryPayload> entry : rawMap.entrySet()) {
            DeckIndexEntryPayload value = entry.getValue();
            if (value == null) {
                throw new IllegalArgumentException("Null entry in deck index for key: " + entry.getKey());
            }
            try {
                result.add(new RemoteDeckEntry(entry.getKey(), value.name(), value.updatedAt(), value.deleted()));
            } catch (NullPointerException e) {
                throw new IllegalArgumentException("Incomplete deck index entry for key: " + entry.getKey(), e);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Serializes a single monthly partition of {@link DailyStats} into a JSON map
     * keyed by ISO-8601 date strings in chronological order.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param month     target {@link YearMonth} partition (must not be
     *                  {@code null})
     * @param partition daily statistics belonging to {@code month} (must not be
     *                  {@code null})
     * @return formatted JSON representation of the monthly partition
     * @throws IllegalArgumentException if any date key does not belong to
     *                                  {@code month}
     */
    public static String statsPartitionToJson(YearMonth month, Map<LocalDate, DailyStats> partition) {
        Objects.requireNonNull(month, "month must not be null");
        Objects.requireNonNull(partition, "partition must not be null");
        Map<String, DailyStatsPayload> map = new TreeMap<>();
        for (Map.Entry<LocalDate, DailyStats> entry : partition.entrySet()) {
            LocalDate date = Objects.requireNonNull(entry.getKey(), "date must not be null");
            if (!YearMonth.from(date).equals(month)) {
                throw new IllegalArgumentException("Date " + date + " does not belong to stats partition " + month);
            }
            DailyStats stats = Objects.requireNonNull(entry.getValue(), "daily stats must not be null");
            if (!stats.isEmpty()) {
                map.put(date.toString(), toDailyStatsPayload(stats));
            }
        }
        return GSON.toJson(map);
    }

    /**
     * Deserializes a monthly statistics JSON map into a chronologically ordered map
     * of {@link LocalDate} to {@link DailyStats}. Returns an empty map when the
     * JSON is {@code null}, blank, or {@code "null"}.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param expectedMonth expected {@link YearMonth} partition for date validation
     *                      (must not be {@code null})
     * @param json          JSON string representing the monthly stats map
     * @return unmodifiable sorted map of daily statistics for {@code expectedMonth}
     * @throws IllegalArgumentException if the JSON is malformed or contains invalid
     *                                  dates or statistics
     */
    public static Map<LocalDate, DailyStats> statsPartitionFromJson(YearMonth expectedMonth, String json) {
        Objects.requireNonNull(expectedMonth, "expectedMonth must not be null");
        if (json == null || json.isBlank() || "null".equals(json.trim())) {
            return Map.of();
        }
        Map<String, DailyStatsPayload> rawMap;
        try {
            rawMap = GSON.fromJson(json, STATS_PARTITION_MAP_TYPE);
        } catch (JsonParseException | IllegalStateException | DateTimeParseException e) {
            throw new IllegalArgumentException("Malformed stats partition JSON for month " + expectedMonth, e);
        }
        if (rawMap == null || rawMap.isEmpty()) {
            return Map.of();
        }
        return parseStatsPartitionMap(expectedMonth, rawMap);
    }

    /**
     * Deserializes the full {@code stats} JSON tree
     * ({@code YYYY-MM -> YYYY-MM-DD ->
     * DailyStats}) returned by remote storage. Returns an empty map when the JSON
     * is {@code null}, blank, or {@code "null"}.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param json JSON string representing all monthly stats partitions
     * @return unmodifiable sorted map of monthly partitions
     * @throws IllegalArgumentException if the JSON is malformed or contains invalid
     *                                  months, dates, or statistics
     */
    public static Map<YearMonth, Map<LocalDate, DailyStats>> allStatsFromJson(String json) {
        if (json == null || json.isBlank() || "null".equals(json.trim())) {
            return Map.of();
        }
        Map<String, Map<String, DailyStatsPayload>> rawMonths;
        try {
            rawMonths = GSON.fromJson(json, ALL_STATS_MAP_TYPE);
        } catch (JsonParseException | IllegalStateException | DateTimeParseException e) {
            throw new IllegalArgumentException("Malformed remote stats JSON", e);
        }
        if (rawMonths == null || rawMonths.isEmpty()) {
            return Map.of();
        }
        Map<YearMonth, Map<LocalDate, DailyStats>> result = new TreeMap<>();
        for (Map.Entry<String, Map<String, DailyStatsPayload>> monthEntry : rawMonths.entrySet()) {
            YearMonth month = parseYearMonth(monthEntry.getKey());
            Map<String, DailyStatsPayload> rawDays = monthEntry.getValue();
            if (rawDays == null || rawDays.isEmpty()) {
                continue;
            }
            Map<LocalDate, DailyStats> days = parseStatsPartitionMap(month, rawDays);
            if (!days.isEmpty()) {
                result.put(month, days);
            }
        }
        return result.isEmpty() ? Map.of() : Collections.unmodifiableMap(result);
    }

    private static <T> T parsePayload(String json, Class<T> type, String label) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Empty JSON for " + label);
        }
        try {
            T payload = GSON.fromJson(json, type);
            if (payload == null) {
                throw new IllegalArgumentException("Null JSON payload for " + label);
            }
            return payload;
        } catch (JsonParseException | IllegalStateException | DateTimeParseException e) {
            throw new IllegalArgumentException("Malformed JSON for " + label, e);
        }
    }

    private static CardPayload toCardPayload(Flashcard card) {
        return new CardPayload(card.getId(), card.getFront(), card.getBack(), card.getType(), card.getStatus(),
                card.getBuriedLogicalDate().orElse(null), card.getFlag(), card.getTags(),
                card.getLinkedCardId().orElse(null), toProgressPayload(card.getProgress()));
    }

    private static Flashcard fromCardPayload(CardPayload payload) {
        if (payload == null) {
            throw new IllegalArgumentException("Null card entry in deck JSON");
        }
        ReviewProgress progress = fromProgressPayload(payload.progress());
        try {
            return Flashcard.restore(payload.id(), payload.front(), payload.back(), progress, payload.type(),
                    payload.status(), payload.buriedLogicalDate(), payload.flag(), payload.tags(),
                    payload.linkedCardId());
        } catch (ValidationException | NullPointerException e) {
            throw new IllegalArgumentException("Invalid card data in JSON", e);
        }
    }

    private static ReviewProgressPayload toProgressPayload(ReviewProgress progress) {
        return new ReviewProgressPayload(progress.getRepetitions(), progress.getIntervalDays(),
                progress.getEaseFactor(), progress.getDueDate().orElse(null), progress.getLapses());
    }

    private static ReviewProgress fromProgressPayload(ReviewProgressPayload payload) {
        if (payload == null) {
            throw new IllegalArgumentException("Missing review progress in card JSON");
        }
        if (payload.dueDate() == null) {
            return ReviewProgress.initial();
        }
        return new ReviewProgress(payload.repetitions(), payload.intervalDays(), payload.easeFactor(),
                payload.dueDate(), payload.lapses());
    }

    private static DailyStatsPayload toDailyStatsPayload(DailyStats stats) {
        return new DailyStatsPayload(stats.againCount(), stats.hardCount(), stats.goodCount(), stats.easyCount(),
                stats.studyTimeMillis(), stats.streakQualified());
    }

    private static Map<LocalDate, DailyStats> parseStatsPartitionMap(YearMonth expectedMonth,
            Map<String, DailyStatsPayload> rawMap) {
        Map<LocalDate, DailyStats> days = new TreeMap<>();
        for (Map.Entry<String, DailyStatsPayload> entry : rawMap.entrySet()) {
            LocalDate date = parseLocalDateInMonth(expectedMonth, entry.getKey());
            DailyStatsPayload payload = entry.getValue();
            if (payload == null) {
                throw new IllegalArgumentException("Null daily stats entry for date: " + date);
            }
            DailyStats daily = new DailyStats(payload.againCount(), payload.hardCount(), payload.goodCount(),
                    payload.easyCount(), payload.studyTimeMillis(), payload.streakQualified());
            if (!daily.isEmpty()) {
                days.put(date, daily);
            }
        }
        return days.isEmpty() ? Map.of() : Collections.unmodifiableMap(days);
    }

    private static LocalDate parseLocalDateInMonth(YearMonth expectedMonth, String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            throw new IllegalArgumentException("Blank date key in stats partition " + expectedMonth);
        }
        LocalDate date;
        try {
            date = LocalDate.parse(rawDate.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid date key in stats partition: " + rawDate, e);
        }
        if (!YearMonth.from(date).equals(expectedMonth)) {
            throw new IllegalArgumentException("Date " + date + " does not belong to stats partition " + expectedMonth);
        }
        return date;
    }

    private static YearMonth parseYearMonth(String rawMonth) {
        if (rawMonth == null || rawMonth.isBlank()) {
            throw new IllegalArgumentException("Blank month key in remote stats");
        }
        try {
            return YearMonth.parse(rawMonth.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid month key in remote stats: " + rawMonth, e);
        }
    }

    private static Gson createGson() {
        return new GsonBuilder().setPrettyPrinting()
                .registerTypeAdapter(Instant.class, isoStringAdapter(Instant::toString, Instant::parse))
                .registerTypeAdapter(LocalDate.class, isoStringAdapter(LocalDate::toString, LocalDate::parse))
                .registerTypeAdapter(LocalTime.class, isoStringAdapter(LocalTime::toString, LocalTime::parse)).create();
    }

    private static <T> TypeAdapter<T> isoStringAdapter(Function<T, String> writer, Function<String, T> reader) {
        return new TypeAdapter<T>() {
            @Override
            public void write(JsonWriter out, T value) throws IOException {
                out.value(writer.apply(value));
            }

            @Override
            public T read(JsonReader in) throws IOException {
                return reader.apply(in.nextString());
            }
        }.nullSafe();
    }
}
