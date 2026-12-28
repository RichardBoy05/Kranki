package it.unibg.kranki.db.serialization;

import java.time.LocalTime;

import it.unibg.kranki.core.types.AppLanguage;

/**
 * JSON serialization schema for
 * {@link it.unibg.kranki.core.model.UserPreferences}.
 *
 * <p>
 * Requirements: REQ-02, REQ-20.
 * </p>
 */
record MetaPayload(LocalTime rolloverTime, AppLanguage language, boolean autoBuryNewCards) {
}
