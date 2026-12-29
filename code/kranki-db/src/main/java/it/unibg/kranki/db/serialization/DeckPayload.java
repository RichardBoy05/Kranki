package it.unibg.kranki.db.serialization;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON serialization schema for {@link it.unibg.kranki.core.model.Deck}.
 *
 * <p>
 * Requirements: REQ-02, REQ-03, REQ-04.
 * </p>
 */
record DeckPayload(String id, String name, Instant updatedAt, Instant lastSyncedAt, LocalDate examDeadline,
        boolean archived, Integer dailyNewCardsLimit, int newCardsStudiedToday, LocalDate newCardsCounterDate,
        Map<String, CardPayload> cards) {

    DeckPayload {
        // Firebase RTDB omits empty maps from JSON, so null must become an empty Map
        cards = (cards == null) ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(cards));
    }
}
