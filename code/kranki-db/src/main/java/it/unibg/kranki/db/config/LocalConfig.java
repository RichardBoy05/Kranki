package it.unibg.kranki.db.config;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Resolves local filesystem paths for application data and tracks the active
 * user identifier. This class performs pure path calculation without executing
 * disk I/O.
 */
public class LocalConfig {

    private static final String SESSION_FILE_NAME = "session.json";
    private static final String USERS_DIR_NAME = "users";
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
        this.activeUid = validateUid(uid);
    }

    /**
     * Sets the identifier of the currently authenticated user.
     *
     * @param uid the non-blank user identifier
     */
    public void setActiveUid(String uid) {
        this.activeUid = validateUid(uid);
    }

    /**
     * Clears the active user identifier (typically on logout).
     */
    public void clearActiveUid() {
        this.activeUid = null;
    }

    /**
     * Returns the identifier of the currently authenticated user.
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
     * @return the {@link Path} to {@code session.json}
     */
    public Path getSessionFile() {
        return rootDirectory.resolve(SESSION_FILE_NAME);
    }

    /**
     * Returns the local data directory dedicated to the currently active user.
     *
     * @return the {@link Path} to {@code users/<activeUid>}
     * @throws IllegalStateException if no user session is currently active
     */
    public Path getUserDirectory() {
        return rootDirectory.resolve(USERS_DIR_NAME).resolve(getActiveUid());
    }

    private static String validateUid(String uid) {
        if (uid == null || uid.isBlank()) {
            throw new IllegalArgumentException("uid must not be null or blank");
        }
        return uid.trim();
    }
}
