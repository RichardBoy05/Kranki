package it.unibg.kranki.db.local;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.RemoteDeckEntry;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.port.LocalRepository;
import it.unibg.kranki.db.config.LocalConfig;
import it.unibg.kranki.db.serialization.JsonCodec;

/**
 * {@link LocalRepository} implementation storing user decks, index tombstones,
 * and preferences as atomic JSON files under the active user's local directory.
 *
 * <p>
 * Requirements: REQ-02, REQ-03, REQ-20, REQ-21, REQ-22.
 * </p>
 */
public class JsonLocalRepository implements LocalRepository {

    private static final Logger LOGGER = LogManager.getLogger(JsonLocalRepository.class);
    private static final String JSON_EXTENSION = ".json";

    private final LocalConfig localConfig;

    /**
     * Creates a local repository rooted at the paths resolved by
     * {@code localConfig}.
     *
     * @param localConfig local filesystem configuration holding the active user ID
     */
    public JsonLocalRepository(LocalConfig localConfig) {
        this.localConfig = Objects.requireNonNull(localConfig, "localConfig must not be null");
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-03, REQ-20.
     * </p>
     */
    @Override
    public synchronized Workspace loadWorkspace() throws StorageException {
        UserPreferences preferences = loadPreferences();
        Map<String, RemoteDeckEntry> indexMap = loadIndexMap();
        Map<String, Instant> tombstones = extractTombstones(indexMap);
        List<Deck> decks = loadDecks();

        try {
            Workspace workspace = Workspace.restore(decks, tombstones, preferences);
            LOGGER.info("Loaded workspace with {} deck(s) and {} tombstone(s)", decks.size(), tombstones.size());
            return workspace;
        } catch (ValidationException | IllegalArgumentException e) {
            throw new StorageException(ErrorCode.STORAGE_READ_FAILED, "Inconsistent local workspace data", e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     */
    @Override
    public synchronized void saveDeck(Deck deck) throws StorageException {
        Objects.requireNonNull(deck, "deck must not be null");
        Path deckFile = localConfig.getDeckFile(deck.getId());
        writeAtomically(deckFile, JsonCodec.toJson(deck));

        Map<String, RemoteDeckEntry> indexMap = loadIndexMap();
        indexMap.put(deck.getId(), new RemoteDeckEntry(deck.getId(), deck.getName(), deck.getUpdatedAt(), false));
        saveIndexMap(indexMap);
        LOGGER.debug("Saved deck {} locally", deck.getId());
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     */
    @Override
    public synchronized void deleteDeck(String deckId, Instant deletedAt) throws StorageException {
        Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        Path deckFile = localConfig.getDeckFile(deckId);
        try {
            Files.deleteIfExists(deckFile);
        } catch (IOException e) {
            throw new StorageException(ErrorCode.STORAGE_WRITE_FAILED,
                    "Failed to delete deck file: " + deckFile.getFileName(), e);
        }

        String cleanId = deckId.trim();
        Map<String, RemoteDeckEntry> indexMap = loadIndexMap();
        indexMap.put(cleanId, new RemoteDeckEntry(cleanId, "", deletedAt, true));
        saveIndexMap(indexMap);
        LOGGER.debug("Deleted deck {} locally and recorded tombstone", cleanId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     */
    @Override
    public synchronized void removeDeckTombstones(Collection<String> deckIds) throws StorageException {
        Objects.requireNonNull(deckIds, "deckIds must not be null");
        if (deckIds.isEmpty() || !Files.exists(localConfig.getDecksIndexFile())) {
            return;
        }

        Map<String, RemoteDeckEntry> indexMap = loadIndexMap();
        boolean changed = false;
        for (String deckId : deckIds) {
            if (deckId == null || deckId.isBlank()) {
                continue;
            }
            String cleanId = deckId.trim();
            RemoteDeckEntry existing = indexMap.get(cleanId);
            if (existing != null && existing.deleted()) {
                indexMap.remove(cleanId);
                changed = true;
            }
        }
        if (changed) {
            saveIndexMap(indexMap);
            LOGGER.debug("Removed synchronized deletion tombstones from local index");
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Override
    public synchronized void savePreferences(UserPreferences preferences) throws StorageException {
        Objects.requireNonNull(preferences, "preferences must not be null");
        writeAtomically(localConfig.getMetaFile(), JsonCodec.toJson(preferences));
        LOGGER.debug("Saved user preferences locally");
    }

    private UserPreferences loadPreferences() throws StorageException {
        Path metaFile = localConfig.getMetaFile();
        if (!Files.exists(metaFile)) {
            return new UserPreferences();
        }
        String json = readFileString(metaFile);
        try {
            return JsonCodec.preferencesFromJson(json);
        } catch (IllegalArgumentException e) {
            throw new StorageException(ErrorCode.STORAGE_READ_FAILED, "Corrupted local preferences file", e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Override
    public synchronized StudyStats loadStats() throws StorageException {
        Path statsDir = localConfig.getStatsDirectory();
        if (!Files.exists(statsDir)) {
            return StudyStats.empty();
        }
        List<Path> statsFiles = listJsonFiles(statsDir, "stats");
        Map<LocalDate, DailyStats> allDays = new TreeMap<>();
        for (Path statsFile : statsFiles) {
            YearMonth month = parseStatsFileMonth(statsFile);
            String json = readFileString(statsFile);
            try {
                allDays.putAll(JsonCodec.statsPartitionFromJson(month, json));
            } catch (IllegalArgumentException e) {
                throw new StorageException(ErrorCode.STORAGE_READ_FAILED,
                        "Corrupted local stats file: " + statsFile.getFileName(), e);
            }
        }
        StudyStats stats = StudyStats.restore(allDays);
        LOGGER.info("Loaded study statistics across {} day(s) from {} partition(s)", allDays.size(), statsFiles.size());
        return stats;
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Override
    public synchronized void saveStatsPartition(YearMonth month, Map<LocalDate, DailyStats> partition)
            throws StorageException {
        Objects.requireNonNull(month, "month must not be null");
        Objects.requireNonNull(partition, "partition must not be null");
        Path partitionFile = localConfig.getStatsPartitionFile(month);
        if (partition.isEmpty()) {
            try {
                Files.deleteIfExists(partitionFile);
                LOGGER.debug("Removed empty local stats partition {}", month);
                return;
            } catch (IOException e) {
                throw new StorageException(ErrorCode.STORAGE_WRITE_FAILED,
                        "Failed to delete empty stats file: " + partitionFile.getFileName(), e);
            }
        }
        String json = JsonCodec.statsPartitionToJson(month, partition);
        writeAtomically(partitionFile, json);
        LOGGER.debug("Saved stats partition {} locally", month);
    }

    private List<Deck> loadDecks() throws StorageException {
        Path decksDir = localConfig.getDecksDirectory();
        if (!Files.exists(decksDir)) {
            return List.of();
        }
        List<Path> deckFiles;
        try (Stream<Path> stream = Files.list(decksDir)) {
            deckFiles = stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(JSON_EXTENSION)).sorted().toList();
        } catch (IOException e) {
            throw new StorageException(ErrorCode.STORAGE_READ_FAILED, "Failed to list local decks directory", e);
        }

        List<Deck> decks = new ArrayList<>(deckFiles.size());
        for (Path deckFile : deckFiles) {
            String json = readFileString(deckFile);
            try {
                decks.add(JsonCodec.deckFromJson(json));
            } catch (IllegalArgumentException e) {
                throw new StorageException(ErrorCode.STORAGE_READ_FAILED,
                        "Corrupted local deck file: " + deckFile.getFileName(), e);
            }
        }
        return decks;
    }

    private Map<String, RemoteDeckEntry> loadIndexMap() throws StorageException {
        Path indexFile = localConfig.getDecksIndexFile();
        if (!Files.exists(indexFile)) {
            return new LinkedHashMap<>();
        }
        String json = readFileString(indexFile);
        List<RemoteDeckEntry> entries;
        try {
            entries = JsonCodec.deckIndexFromJson(json);
        } catch (IllegalArgumentException e) {
            throw new StorageException(ErrorCode.STORAGE_READ_FAILED, "Corrupted local deck index file", e);
        }
        Map<String, RemoteDeckEntry> map = new LinkedHashMap<>();
        for (RemoteDeckEntry entry : entries) {
            map.put(entry.deckId(), entry);
        }
        return map;
    }

    private static Map<String, Instant> extractTombstones(Map<String, RemoteDeckEntry> indexMap) {
        Map<String, Instant> tombstones = new LinkedHashMap<>();
        for (RemoteDeckEntry entry : indexMap.values()) {
            if (entry.deleted()) {
                tombstones.put(entry.deckId(), entry.updatedAt());
            }
        }
        return tombstones;
    }

    private void saveIndexMap(Map<String, RemoteDeckEntry> indexMap) throws StorageException {
        String json = JsonCodec.deckIndexToJson(indexMap.values());
        writeAtomically(localConfig.getDecksIndexFile(), json);
    }

    private static List<Path> listJsonFiles(Path directory, String directoryLabel) throws StorageException {
        try (Stream<Path> stream = Files.list(directory)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(JSON_EXTENSION)).sorted().toList();
        } catch (IOException e) {
            throw new StorageException(ErrorCode.STORAGE_READ_FAILED,
                    "Failed to list local " + directoryLabel + " directory", e);
        }
    }

    private static YearMonth parseStatsFileMonth(Path statsFile) throws StorageException {
        String fileName = statsFile.getFileName().toString();
        String stem = fileName.substring(0, fileName.length() - JSON_EXTENSION.length());
        try {
            return YearMonth.parse(stem);
        } catch (DateTimeParseException e) {
            throw new StorageException(ErrorCode.STORAGE_READ_FAILED, "Invalid local stats file name: " + fileName, e);
        }
    }

    private static String readFileString(Path file) throws StorageException {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new StorageException(ErrorCode.STORAGE_READ_FAILED,
                    "Failed to read local file: " + file.getFileName(), e);
        }
    }

    private static void writeAtomically(Path targetFile, String content) throws StorageException {
        try {
            Path parent = targetFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tempFile = targetFile.resolveSibling(targetFile.getFileName() + ".tmp");
            Files.writeString(tempFile, content, StandardCharsets.UTF_8);
            moveReplacing(tempFile, targetFile);
        } catch (IOException e) {
            throw new StorageException(ErrorCode.STORAGE_WRITE_FAILED,
                    "Failed to write local file: " + targetFile.getFileName(), e);
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            LOGGER.debug("Atomic move not supported; falling back to standard replace", e);
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
