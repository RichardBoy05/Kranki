package it.unibg.kranki.db.serialization;

import java.time.LocalTime;

import it.unibg.kranki.core.types.AppLanguage;

/**
 * JSON serialization schema for
 * {@link it.unibg.kranki.core.model.UserPreferences}.
 */
record MetaPayload(LocalTime rolloverTime, AppLanguage language, boolean autoBuryNewCards) {
}
