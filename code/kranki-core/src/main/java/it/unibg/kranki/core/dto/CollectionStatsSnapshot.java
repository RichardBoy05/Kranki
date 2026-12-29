package it.unibg.kranki.core.dto;

/**
 * Immutable snapshot of the current deck and flashcard collection breakdown
 * computed live from the active workspace.
 *
 * <p>
 * The four flashcard status counts ({@code newCardsCount},
 * {@code reviewCardsCount}, {@code suspendedCardsCount}, and
 * {@code buriedCardsCount}) form a mutually exclusive partition of
 * {@code totalCardsCount}.
 * </p>
 *
 * <p>
 * Requirements: REQ-21.
 * </p>
 *
 * @param activeDecksCount    number of non-archived decks ({@code >= 0})
 * @param archivedDecksCount  number of archived decks ({@code >= 0})
 * @param totalCardsCount     total flashcards across all decks ({@code >= 0})
 * @param newCardsCount       effectively active, never-studied flashcards
 *                            ({@code >= 0})
 * @param reviewCardsCount    effectively active flashcards studied at least
 *                            once ({@code >= 0})
 * @param suspendedCardsCount indefinitely suspended flashcards ({@code >= 0})
 * @param buriedCardsCount    flashcards currently buried for the logical day
 *                            ({@code >= 0})
 */
public record CollectionStatsSnapshot(int activeDecksCount, int archivedDecksCount, int totalCardsCount,
        int newCardsCount, int reviewCardsCount, int suspendedCardsCount, int buriedCardsCount) {

    /**
     * Validates collection breakdown counts and partition consistency upon
     * construction.
     */
    public CollectionStatsSnapshot {
        requireNonNegative(activeDecksCount, "activeDecksCount");
        requireNonNegative(archivedDecksCount, "archivedDecksCount");
        requireNonNegative(totalCardsCount, "totalCardsCount");
        requireNonNegative(newCardsCount, "newCardsCount");
        requireNonNegative(reviewCardsCount, "reviewCardsCount");
        requireNonNegative(suspendedCardsCount, "suspendedCardsCount");
        requireNonNegative(buriedCardsCount, "buriedCardsCount");
        long partitionSum = (long) newCardsCount + reviewCardsCount + suspendedCardsCount + buriedCardsCount;
        if (totalCardsCount != partitionSum) {
            throw new IllegalArgumentException(
                    "totalCardsCount (" + totalCardsCount + ") must equal status partition sum (" + partitionSum + ")");
        }
    }

    /**
     * Validates that a collection count is non-negative.
     *
     * @param value     count value to check
     * @param fieldName descriptive field name for error messages
     */
    private static void requireNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative, got: " + value);
        }
    }
}
