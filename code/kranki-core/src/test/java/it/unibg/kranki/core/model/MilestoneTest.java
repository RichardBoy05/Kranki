package it.unibg.kranki.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link Milestone} tier calculations and threshold progression
 * on both volume and streak gamification tracks.
 *
 * <p>
 * Requirements: REQ-22.
 * </p>
 */
class MilestoneTest {

    /**
     * Verifies that each milestone track exposes its expected immutable thresholds
     * and maximum tier index.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-22: Milestone tracks expose expected immutable thresholds and max tier")
    void exposesExpectedThresholdsAndMaxTier() {
        assertEquals(List.of(100, 500, 2_000, 5_000, 15_000), Milestone.VOLUME.getThresholds());
        assertEquals(List.of(7, 21, 50, 100, 365), Milestone.STREAK.getThresholds());
        assertEquals(5, Milestone.VOLUME.getMaxTier());
        assertEquals(5, Milestone.STREAK.getMaxTier());

        List<Integer> volumeThresholds = Milestone.VOLUME.getThresholds();
        assertThrows(UnsupportedOperationException.class, () -> volumeThresholds.add(50_000));
    }

    /**
     * Verifies tier, unlocked target, and next target across boundary values for
     * the {@link Milestone#VOLUME} track.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-22: Volume milestone computes tiers and targets across all boundaries")
    void volumeTrackComputesTiersAndTargetsAcrossBoundaries() {
        assertEquals(0, Milestone.VOLUME.tierFor(0));
        assertEquals(0, Milestone.VOLUME.unlockedTargetFor(99));
        assertEquals(100, Milestone.VOLUME.nextTargetFor(99));

        assertEquals(1, Milestone.VOLUME.tierFor(100));
        assertEquals(100, Milestone.VOLUME.unlockedTargetFor(100));
        assertEquals(500, Milestone.VOLUME.nextTargetFor(100));

        assertEquals(2, Milestone.VOLUME.tierFor(500));
        assertEquals(3, Milestone.VOLUME.tierFor(2_000));
        assertEquals(4, Milestone.VOLUME.tierFor(5_000));
        assertEquals(5_000, Milestone.VOLUME.unlockedTargetFor(14_999));
        assertEquals(15_000, Milestone.VOLUME.nextTargetFor(14_999));

        assertEquals(5, Milestone.VOLUME.tierFor(15_000));
        assertEquals(15_000, Milestone.VOLUME.unlockedTargetFor(25_000));
        assertEquals(15_000, Milestone.VOLUME.nextTargetFor(25_000));
    }

    /**
     * Verifies tier, unlocked target, and next target across boundary values for
     * the {@link Milestone#STREAK} track.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-22: Streak milestone computes tiers and targets across all boundaries")
    void streakTrackComputesTiersAndTargetsAcrossBoundaries() {
        assertEquals(0, Milestone.STREAK.tierFor(6));
        assertEquals(0, Milestone.STREAK.unlockedTargetFor(6));
        assertEquals(7, Milestone.STREAK.nextTargetFor(6));

        assertEquals(1, Milestone.STREAK.tierFor(7));
        assertEquals(7, Milestone.STREAK.unlockedTargetFor(7));
        assertEquals(21, Milestone.STREAK.nextTargetFor(7));

        assertEquals(2, Milestone.STREAK.tierFor(21));
        assertEquals(3, Milestone.STREAK.tierFor(50));
        assertEquals(4, Milestone.STREAK.tierFor(100));

        assertEquals(5, Milestone.STREAK.tierFor(365));
        assertEquals(365, Milestone.STREAK.unlockedTargetFor(400));
        assertEquals(365, Milestone.STREAK.nextTargetFor(400));
    }

    /**
     * Verifies that negative metric values are rejected on all milestone query
     * methods.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-22: Negative metric values are rejected")
    void rejectsNegativeMetricValues() {
        assertThrows(IllegalArgumentException.class, () -> Milestone.VOLUME.tierFor(-1));
        assertThrows(IllegalArgumentException.class, () -> Milestone.VOLUME.unlockedTargetFor(-1));
        assertThrows(IllegalArgumentException.class, () -> Milestone.STREAK.nextTargetFor(-5));
    }
}