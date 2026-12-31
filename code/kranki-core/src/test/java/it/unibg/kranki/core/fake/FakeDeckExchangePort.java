package it.unibg.kranki.core.fake;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ImportExportException;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.port.DeckExchangePort;

/**
 * In-memory fake implementation of {@link DeckExchangePort} for testing deck
 * export sanitization and import orchestration without accessing the OS
 * filesystem.
 *
 * <p>
 * Clones decks via {@link Deck#copySnapshot()} on seed, export, and import so
 * callers cannot accidentally share mutable instances across boundaries.
 * </p>
 */
public class FakeDeckExchangePort implements DeckExchangePort {

    private final Map<Path, Deck> files = new LinkedHashMap<>();
    private Deck lastExportedDeck;
    private Path lastExportedPath;
    private ImportExportException exportFailure;
    private ImportExportException importFailure;

    /**
     * Creates an empty fake deck exchange port with no pre-seeded files.
     */
    public FakeDeckExchangePort() {
        // Initialized with an empty in-memory file map.
    }

    @Override
    public void exportDeck(Deck deck, Path targetFile) throws ImportExportException {
        Objects.requireNonNull(deck, "deck must not be null");
        Objects.requireNonNull(targetFile, "targetFile must not be null");
        if (exportFailure != null) {
            throw exportFailure;
        }
        Deck snapshot = deck.copySnapshot();
        files.put(targetFile, snapshot);
        lastExportedDeck = snapshot;
        lastExportedPath = targetFile;
    }

    @Override
    public Deck importDeck(Path sourceFile) throws ImportExportException {
        Objects.requireNonNull(sourceFile, "sourceFile must not be null");
        if (importFailure != null) {
            throw importFailure;
        }
        Deck stored = files.get(sourceFile);
        if (stored == null) {
            throw new ImportExportException(ErrorCode.IMPORT_FAILED, "File not found in fake storage: " + sourceFile);
        }
        return stored.copySnapshot();
    }

    /**
     * Seeds a deck snapshot at {@code path} so subsequent {@link #importDeck(Path)}
     * calls can load it.
     *
     * @param path virtual file path (must not be {@code null})
     * @param deck deck to store as a snapshot (must not be {@code null})
     */
    public void seedFile(Path path, Deck deck) {
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(deck, "deck must not be null");
        files.put(path, deck.copySnapshot());
    }

    /**
     * Configures an exception thrown by {@link #exportDeck(Deck, Path)}.
     *
     * @param exportFailure exception to throw, or {@code null} to disable
     */
    public void setExportFailure(ImportExportException exportFailure) {
        this.exportFailure = exportFailure;
    }

    /**
     * Configures an exception thrown by {@link #importDeck(Path)}.
     *
     * @param importFailure exception to throw, or {@code null} to disable
     */
    public void setImportFailure(ImportExportException importFailure) {
        this.importFailure = importFailure;
    }

    /**
     * Returns a defensive snapshot of the deck passed to the most recent
     * {@link #exportDeck(Deck, Path)} call, if any.
     *
     * @return {@link Optional} containing the last exported deck snapshot
     */
    public Optional<Deck> getLastExportedDeck() {
        return lastExportedDeck == null ? Optional.empty() : Optional.of(lastExportedDeck.copySnapshot());
    }

    /**
     * Returns the target path passed to the most recent
     * {@link #exportDeck(Deck, Path)} call, if any.
     *
     * @return {@link Optional} containing the last exported path
     */
    public Optional<Path> getLastExportedPath() {
        return Optional.ofNullable(lastExportedPath);
    }

    /**
     * Checks whether a deck snapshot currently exists at {@code path}.
     *
     * @param path virtual path to check
     * @return {@code true} if a file is present at {@code path}
     */
    public boolean hasFile(Path path) {
        return files.containsKey(path);
    }
}
