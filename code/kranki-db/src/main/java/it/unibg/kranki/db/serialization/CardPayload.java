package it.unibg.kranki.db.serialization;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;

/**
 * JSON serialization schema for {@link it.unibg.kranki.core.model.Flashcard}.
 *
 * <p>
 * Requirements: REQ-02, REQ-04.
 * </p>
 */
record CardPayload(String id, String front, String back, CardType type, CardStatus status, LocalDate buriedLogicalDate,
        CardFlag flag, Set<String> tags, String linkedCardId, ReviewProgressPayload progress) {
    CardPayload {
        // Firebase RTDB omits empty collections from JSON, so null must become an empty
        // Set
        tags = (tags == null) ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(tags));
    }
}
