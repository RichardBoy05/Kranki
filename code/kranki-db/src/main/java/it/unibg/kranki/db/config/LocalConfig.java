package it.unibg.kranki.db.config;

import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Objects;

/**
 * Resolves local filesystem paths for application data and tracks the active
 * user identifier. This class performs pure path calculation without executing
 * disk I/O.
 *
 * <p>
 * Requirements: REQ-01, REQ-02, REQ-03, REQ-20, REQ-21, REQ-22.
 * </p>
 */
public class LocalConfig {

    private static final String SESSION_FILE_NAME = "session.json";
    private static final String USERS_DIR_NAME = "users";
    private static final String DECKS_DIR_NAME = "decks";
    private static final String DECKS_INDEX_FILE_NAME = "decksIndex.json";
    private static final String META_FILE_NAME = "meta.json";
    private static final String STATS_DIR_NAME = "stats";
    private static final String JSON_EXTENSION = ".json";
    private final Path rootDirectory;
    private String activeUid;

    /**
     * Creates a configuration rooted at {@code <user.home>/.kranki/db}.
     */
    public LocalConfig() {
        this(Path.of(System.getProperty("user.home"), ".kranki", "db"));
    }

    /**
     * Creates a configuration rooted at the specified directory (useful for
     * testing).
     *
     * @param rootDirectory the base directory for local persistence
     */
    public LocalConfig(Path rootDirectory) {
        this.rootDirectory = Objects.requireNonNull(rootDirectory, "rootDirectory must not be null").toAbsolutePath()
                .normalize();
    }

    /**
     * Creates a configuration rooted at the specified directory with an active user
     * already set.
     *
     * @param rootDirectory the base directory for local persistence
     * @param uid           the active user identifier
     */
    public LocalConfig(Path rootDirectory, String uid) {
        this(rootDirectory);
        this.activeUid = validateIdentifier(uid, "uid");
    }

    /**
     * Sets the identifier of the currently authenticated user.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @param uid the non-blank user identifier
     */
    public void setActiveUid(String uid) {
        this.activeUid = validateIdentifier(uid, "uid");
    }

    /**
     * Clears the active user identifier (typically on logout).
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    public void clearActiveUid() {
        this.activeUid = null;
    }

    /**
     * Returns the identifier of the currently authenticated user.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @return the active user identifier
     * @throws IllegalStateException if no user session is currently active
     */
    public String getActiveUid() {
        if (activeUid == null) {
            throw new IllegalStateException("No active user session");
        }
        return activeUid;
    }

    /**
     * Returns the path to the global session file used to restore login at startup.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     *
     * @return the {@link Path} to {@code session.json}
     */
    public Path getSessionFile() {
        return rootDirectory.resolve(SESSION_FILE_NAME);
    }

    /**
     * Returns the local data directory dedicated to the currently active user.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     *
     * @return the {@link Path} to {@code users/<activeUid>}
     * @throws IllegalStateException if no user session is currently active
     */
    public Path getUserDirectory() {
        return rootDirectory.resolve(USERS_DIR_NAME).resolve(getActiveUid());
    }

    private static String validateIdentifier(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        String trimmed = value.trim();
        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..")) {
            throw new IllegalArgumentException(fieldName + " contains invalid path characters");
        }
        return trimmed;
    }

    /**
     * Returns the directory containing individual deck JSON files for the active
     * user.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @return the {@link Path} to {@code users/<activeUid>/decks}
     * @throws IllegalStateException if no user session is currently active
     */
    public Path getDecksDirectory() {
        return getUserDirectory().resolve(DECKS_DIR_NAME);
    }

    /**
     * Returns the JSON file path for a specific deck belonging to the active user.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @param deckId unique identifier of the deck (must not be {@code null}, blank,
     *               or contain path separators)
     * @return the {@link Path} to {@code users/<activeUid>/decks/<deckId>.json}
     * @throws IllegalStateException    if no user session is currently active
     * @throws IllegalArgumentException if {@code deckId} is invalid
     */
    public Path getDeckFile(String deckId) {
        String safeId = validateIdentifier(deckId, "deckId");
        return getDecksDirectory().resolve(safeId + JSON_EXTENSION);
    }

    /**
     * Returns the path to the active user's local deck index file (including
     * deletion tombstones).
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @return the {@link Path} to {@code users/<activeUid>/decksIndex.json}
     * @throws IllegalStateException if no user session is currently active
     */
    public Path getDecksIndexFile() {
        return getUserDirectory().resolve(DECKS_INDEX_FILE_NAME);
    }

    /**
     * Returns the path to the active user's metadata file (preferences).
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @return the {@link Path} to {@code users/<activeUid>/meta.json}
     * @throws IllegalStateException if no user session is currently active
     */
    public Path getMetaFile() {
        return getUserDirectory().resolve(META_FILE_NAME);
    }

    /**
     * Returns the directory containing monthly study-statistics JSON files for the
     * active user.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @return the {@link Path} to {@code users/<activeUid>/stats}
     * @throws IllegalStateException if no user session is currently active
     */
    public Path getStatsDirectory() {
        return getUserDirectory().resolve(STATS_DIR_NAME);
    }

    /**
     * Returns the JSON file path for a specific monthly study-statistics partition
     * belonging to the active user.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param month target {@link YearMonth} partition (must not be {@code null})
     * @return the {@link Path} to {@code users/<activeUid>/stats/<YYYY-MM>.json}
     * @throws IllegalStateException if no user session is currently active
     * @throws NullPointerException  if {@code month} is {@code null}
     */
    public Path getStatsPartitionFile(YearMonth month) {
        Objects.requireNonNull(month, "month must not be null");
        return getStatsDirectory().resolve(month + JSON_EXTENSION);
    }
}
