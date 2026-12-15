package it.unibg.kranki.db.local;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ImportExportException;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.port.DeckExchangePort;
import it.unibg.kranki.db.serialization.JsonCodec;

/**
 * {@link DeckExchangePort} implementation supporting standalone {@code .json}
 * files and compressed {@code .kranki} (ZIP) deck archives.
 */
public class JsonDeckExchange implements DeckExchangePort{

    private static final Logger LOGGER = LogManager.getLogger(JsonDeckExchange.class);

    private static final String JSON_EXTENSION = ".json";
    private static final String KRANKI_EXTENSION = ".kranki";
    private static final String ARCHIVE_DECK_ENTRY = "deck.json";
    private static final int MAX_DECK_JSON_BYTES = 10 * 1024 * 1024; // 10 MB safety limit

    /**
     * {@inheritDoc}
     */
    @Override
    public void exportDeck(Deck deck, Path targetFile) throws ImportExportException {
        Objects.requireNonNull(deck, "deck must not be null");
        Objects.requireNonNull(targetFile, "targetFile must not be null");

        Path normalizedTarget = targetFile.toAbsolutePath().normalize();
        String fileName = normalizedTarget.getFileName().toString().toLowerCase(Locale.ROOT);
        String json = JsonCodec.toJson(deck);

        try {
            byte[] content;
            if (fileName.endsWith(JSON_EXTENSION)) {
                content = json.getBytes(StandardCharsets.UTF_8);
            } else if (fileName.endsWith(KRANKI_EXTENSION)) {
                content = createKrankiArchiveBytes(json);
            } else {
                throw new ImportExportException(ErrorCode.EXPORT_FAILED,
                        "Unsupported export format: " + normalizedTarget.getFileName());
            }
            writeAtomically(normalizedTarget, content);
            LOGGER.info("Exported deck '{}' to {}", deck.getName(), normalizedTarget.getFileName());
        } catch (IOException e) {
            throw new ImportExportException(ErrorCode.EXPORT_FAILED,
                    "Failed to export deck to file: " + normalizedTarget.getFileName(), e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Deck importDeck(Path sourceFile) throws ImportExportException {
        Objects.requireNonNull(sourceFile, "sourceFile must not be null");
        Path normalizedSource = sourceFile.toAbsolutePath().normalize();
        validateReadableSourceFile(normalizedSource);

        String fileName = normalizedSource.getFileName().toString().toLowerCase(Locale.ROOT);
        String json;
        if (fileName.endsWith(JSON_EXTENSION)) {
            json = readPlainJson(normalizedSource);
        } else if (fileName.endsWith(KRANKI_EXTENSION)) {
            json = readKrankiJson(normalizedSource);
        } else {
            throw new ImportExportException(ErrorCode.IMPORT_INVALID_FILE,
                    "Unsupported import format: " + normalizedSource.getFileName());
        }

        try {
            Deck deck = JsonCodec.deckFromJson(json);
            LOGGER.info("Imported deck '{}' from {}", deck.getName(), normalizedSource.getFileName());
            return deck;
        } catch (IllegalArgumentException e) {
            throw new ImportExportException(ErrorCode.IMPORT_INVALID_FILE,
                    "Corrupted or invalid deck content in file: " + normalizedSource.getFileName(), e);
        }
    }

    private static void validateReadableSourceFile(Path sourceFile) throws ImportExportException {
        if (!Files.isRegularFile(sourceFile) || !Files.isReadable(sourceFile)) {
            throw new ImportExportException(ErrorCode.IMPORT_FAILED,
                    "Import file does not exist or is not readable: " + sourceFile.getFileName());
        }
    }

    private static String readPlainJson(Path sourceFile) throws ImportExportException {
        try {
            if (Files.size(sourceFile) > MAX_DECK_JSON_BYTES) {
                throw new ImportExportException(ErrorCode.IMPORT_INVALID_FILE,
                        "Import JSON file exceeds maximum allowed size");
            }
            return Files.readString(sourceFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ImportExportException(ErrorCode.IMPORT_FAILED,
                    "Failed to read import file: " + sourceFile.getFileName(), e);
        }
    }

    private static String readKrankiJson(Path sourceFile) throws ImportExportException {
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(sourceFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                validateZipEntryName(entry.getName());
                if (!entry.isDirectory() && ARCHIVE_DECK_ENTRY.equals(entry.getName())) {
                    byte[] bytes = zis.readNBytes(MAX_DECK_JSON_BYTES + 1);
                    if (bytes.length > MAX_DECK_JSON_BYTES) {
                        throw new ImportExportException(ErrorCode.IMPORT_INVALID_FILE,
                                "Deck archive entry exceeds maximum allowed size");
                    }
                    return new String(bytes, StandardCharsets.UTF_8);
                }
            }
            throw new ImportExportException(ErrorCode.IMPORT_INVALID_FILE,
                    "Missing " + ARCHIVE_DECK_ENTRY + " inside .kranki archive");
        } catch (ZipException e) {
            throw new ImportExportException(ErrorCode.IMPORT_INVALID_FILE,
                    "Corrupted .kranki archive: " + sourceFile.getFileName(), e);
        } catch (IOException e) {
            throw new ImportExportException(ErrorCode.IMPORT_FAILED,
                    "Failed to read .kranki archive: " + sourceFile.getFileName(), e);
        }
    }

    private static void validateZipEntryName(String entryName) throws ImportExportException {
        if (entryName == null || entryName.contains("..")
                || entryName.startsWith("/") || entryName.startsWith("\\")) {
            throw new ImportExportException(ErrorCode.IMPORT_INVALID_FILE,
                    "Invalid entry path inside .kranki archive");
        }
    }

    private static byte[] createKrankiArchiveBytes(String json) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry(ARCHIVE_DECK_ENTRY));
            zos.write(json.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }

    private static void writeAtomically(Path targetFile, byte[] content) throws IOException {
        Path parent = targetFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tempFile = targetFile.resolveSibling(targetFile.getFileName() + ".tmp");
        Files.write(tempFile, content);
        moveReplacing(tempFile, targetFile);
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            LOGGER.debug("Atomic move not supported; falling back to standard replace", e);
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
