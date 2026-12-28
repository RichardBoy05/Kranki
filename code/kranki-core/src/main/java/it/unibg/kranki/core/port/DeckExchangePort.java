package it.unibg.kranki.core.port;

import java.nio.file.Path;

import it.unibg.kranki.core.exception.ImportExportException;
import it.unibg.kranki.core.model.Deck;

/**
 * Port interface defining local deck export and import operations across
 * supported exchange formats ({@code .json} and {@code .kranki}).
 *
 * <p>
 * Requirements: REQ-04.
 * </p>
 */
public interface DeckExchangePort {
    /**
     * Exports a deck to the specified local target file.
     *
     * @param deck       the deck to export (must not be {@code null})
     * @param targetFile destination file path ending with {@code .json} or
     *                   {@code .kranki}
     * @throws ImportExportException if the format is unsupported or writing the
     *                               file fails
     */
    void exportDeck(Deck deck, Path targetFile) throws ImportExportException;

    /**
     * Imports a deck from the specified local exchange file.
     *
     * @param sourceFile source file path ending with {@code .json} or
     *                   {@code .kranki}
     * @return the reconstructed {@link Deck}
     * @throws ImportExportException if the file cannot be read, is corrupted, or
     *                               has an unsupported format
     */
    Deck importDeck(Path sourceFile) throws ImportExportException;
}
