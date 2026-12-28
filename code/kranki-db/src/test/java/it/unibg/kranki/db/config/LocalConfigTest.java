package it.unibg.kranki.db.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.time.YearMonth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit tests for {@link LocalConfig}.
 *
 * <p>
 * Requirements: REQ-01, REQ-02, REQ-21.
 * </p>
 */
class LocalConfigTest {
    /**
     * Verifies that the default constructor targets {@code <user.home>/.kranki/db}
     * for the persisted session file.
     *
     * <p>
     * Requirements: REQ-01.
     * </p>
     */
    @Test
    @DisplayName("REQ-01: Resolves default session path under user home directory")
    void resolvesDefaultRootDirectoryUnderUserHome() {
        LocalConfig config = new LocalConfig();
        Path expectedSession = Path.of(System.getProperty("user.home"), ".kranki", "db", "session.json")
                .toAbsolutePath().normalize();

        assertEquals(expectedSession, config.getSessionFile());
    }

    /**
     * Verifies that constructing {@link LocalConfig} with a {@code null} root
     * directory throws a {@link NullPointerException}.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Rejects null root directory")
    void rejectsNullRootDirectory() {
        assertThrows(NullPointerException.class, () -> new LocalConfig(null));
    }

    /**
     * Verifies that the global session file is accessible without an active user
     * while all user-scoped paths require an active UID.
     *
     * <p>
     * Requirements: REQ-01, REQ-02, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02, REQ-21: Requires active UID for user-scoped local paths")
    void resolvesSessionFileAndRejectsUserPathsWithoutActiveSession(@TempDir Path tempDir) {
        LocalConfig config = new LocalConfig(tempDir);
        YearMonth april = YearMonth.of(2026, 4);

        assertEquals(tempDir.toAbsolutePath().normalize().resolve("session.json"), config.getSessionFile());
        assertThrows(IllegalStateException.class, config::getActiveUid);
        assertThrows(IllegalStateException.class, config::getUserDirectory);
        assertThrows(IllegalStateException.class, config::getDecksDirectory);
        assertThrows(IllegalStateException.class, () -> config.getDeckFile("deck-1"));
        assertThrows(IllegalStateException.class, config::getDecksIndexFile);
        assertThrows(IllegalStateException.class, config::getMetaFile);
        assertThrows(IllegalStateException.class, config::getStatsDirectory);
        assertThrows(IllegalStateException.class, () -> config.getStatsPartitionFile(april));
    }

    /**
     * Verifies that all user-scoped local paths (decks, deck index, preferences
     * metadata, and monthly statistics partitions) resolve cleanly under
     * {@code users/<uid>}.
     *
     * <p>
     * Requirements: REQ-02, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21: Resolves all user-scoped deck, index, meta, and stats paths")
    void resolvesAllUserScopedPathsForActiveSession(@TempDir Path tempDir) {
        LocalConfig config = new LocalConfig(tempDir, " user-123 ");
        Path userDir = tempDir.toAbsolutePath().normalize().resolve("users").resolve("user-123");

        assertEquals("user-123", config.getActiveUid());
        assertEquals(userDir, config.getUserDirectory());
        assertEquals(userDir.resolve("decks"), config.getDecksDirectory());
        assertEquals(userDir.resolve("decks").resolve("deck-1.json"), config.getDeckFile(" deck-1 "));
        assertEquals(userDir.resolve("decksIndex.json"), config.getDecksIndexFile());
        assertEquals(userDir.resolve("meta.json"), config.getMetaFile());
        assertEquals(userDir.resolve("stats"), config.getStatsDirectory());
        assertEquals(userDir.resolve("stats").resolve("2026-04.json"),
                config.getStatsPartitionFile(YearMonth.of(2026, 4)));
    }

    /**
     * Verifies that setting, switching, and clearing the active UID updates path
     * resolution and disables user-scoped access after logout.
     *
     * <p>
     * Requirements: REQ-01, REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02: Switches and clears active user identifier cleanly")
    void updatesAndClearsActiveUidLifecycle(@TempDir Path tempDir) {
        LocalConfig config = new LocalConfig(tempDir);
        Path usersDir = tempDir.toAbsolutePath().normalize().resolve("users");

        config.setActiveUid("uid-a");
        assertEquals(usersDir.resolve("uid-a"), config.getUserDirectory());

        config.setActiveUid("uid-b");
        assertEquals("uid-b", config.getActiveUid());
        assertEquals(usersDir.resolve("uid-b"), config.getUserDirectory());

        config.clearActiveUid();
        assertThrows(IllegalStateException.class, config::getActiveUid);
    }

    /**
     * Verifies that null, blank, or path-traversal identifiers are rejected for
     * both user IDs and deck IDs, and that null statistics months are rejected.
     *
     * <p>
     * Requirements: REQ-01, REQ-02, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-01, REQ-02, REQ-21: Rejects blank, traversal identifiers, and null stats month")
    void rejectsBlankOrPathTraversalIdentifiers(@TempDir Path tempDir) {
        LocalConfig config = new LocalConfig(tempDir, "valid-uid");

        assertThrows(IllegalArgumentException.class, () -> config.setActiveUid(null));
        assertThrows(IllegalArgumentException.class, () -> config.setActiveUid("  "));
        assertThrows(IllegalArgumentException.class, () -> config.setActiveUid("../other"));
        assertThrows(IllegalArgumentException.class, () -> config.setActiveUid("a/b"));
        assertThrows(IllegalArgumentException.class, () -> config.setActiveUid("a\\b"));

        assertThrows(IllegalArgumentException.class, () -> config.getDeckFile(null));
        assertThrows(IllegalArgumentException.class, () -> config.getDeckFile(" "));
        assertThrows(IllegalArgumentException.class, () -> config.getDeckFile("../secret"));
        assertThrows(IllegalArgumentException.class, () -> config.getDeckFile("sub/deck"));
        assertThrows(IllegalArgumentException.class, () -> config.getDeckFile("sub\\deck"));

        assertThrows(NullPointerException.class, () -> config.getStatsPartitionFile(null));
    }
}
