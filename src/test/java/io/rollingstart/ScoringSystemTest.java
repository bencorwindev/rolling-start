package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ScoringSystemTest {
    @Test void validInputs(){
        assertDoesNotThrow(() -> new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3));
    }
    @Test void invalidName(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        });
        assertEquals("Name cannot be null or empty", exception.getMessage());
    }
    @Test void invalidRacePointsNull(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "Test", null, 5, 3, 3);
        });
        assertEquals("Race points cannot be null or empty", exception.getMessage());
    }
    @Test void invalidRacePointsEmpty(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "Test", List.of(), 5, 3, 3);
        });
        assertEquals("Race points cannot be null or empty", exception.getMessage());
    }
    @Test void invalidRacePointsNegative(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "Test", List.of(10, 8, -6, 4, 2), 5, 3, 3);
        });
        assertEquals("Race points cannot be negative", exception.getMessage());
    }
    @Test void invalidRacePointsNotDescending(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "Test", List.of(10, 8, 6, 7, 2), 5, 3, 3);
        });
        assertEquals("Race points must be in descending order", exception.getMessage());
    }
    @Test void equalPoints(){
        assertDoesNotThrow(() -> new ScoringSystem(1, "Test", List.of(10, 8, 8, 4, 2), 5, 3, 3));
    }
    @Test void invalidPoleBonus(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), -5, 3, 3);
        });
        assertEquals("Pole bonus cannot be negative", exception.getMessage());
    }
    @Test void invalidFastestLapBonus(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, -3, 3);
        });
        assertEquals("Fastest lap bonus cannot be negative", exception.getMessage());
    }
    @Test void invalidFastestLapCutoff(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, -3);
        });
        assertEquals("Fastest lap cutoff cannot be negative", exception.getMessage());
    }
    @Test void invalidRacePointsContainsNull(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new ScoringSystem(1, "Test", Arrays.asList(10, null, 6), 5, 3, 3);
        });
        assertEquals("Race points cannot contain null values", exception.getMessage());
    }
    @Test void attemptToModifyInputList(){
        List<Integer> racePoints = new ArrayList<>(List.of(10, 8, 6, 4, 2));
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", racePoints, 5, 3, 3);
        racePoints.set(0, 0);
        assertEquals(10, scoringSystem.getRacePoints().get(0));
    }
    @Test void returnedListIsUnmodifiable(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        assertThrows(UnsupportedOperationException.class, () -> {
            scoringSystem.getRacePoints().set(0, 0);
        });
    }
    @Test void scoringPositionsIgnoresZeroes(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 0, 0), 5, 3, 3);
        assertEquals(3, scoringSystem.scoringPositions());
    }
    @Test void toStringHasNoTrailingDash(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6), 5, 3, 3);
        assertEquals("Test: 10-8-6, pole +5, fastest lap +3 (cutoff: 3)", scoringSystem.toString());
    }
    @Test void isPositionEligibleForFastestLapNoCutoff(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 0);
        assertTrue(scoringSystem.isEligibleForFastestLap(1));
    }
    @Test void isEligibleForFastestLapAtCutoff(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        assertTrue(scoringSystem.isEligibleForFastestLap(3));
    }
    @Test void isNotEligibleForFastestLapAboveCutoff(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        assertTrue(!scoringSystem.isEligibleForFastestLap(4));
    }
    @Test void pointsForFirstPosition(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        assertEquals(10, scoringSystem.pointsForPosition(1));
    }
    @Test void pointsForLastPosition(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        assertEquals(2, scoringSystem.pointsForPosition(5));
    }
    @Test void pointsForOneAfterLast(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        assertEquals(0, scoringSystem.pointsForPosition(6));
    }
    @Test void pointsForPositionZero(){
        ScoringSystem scoringSystem = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            scoringSystem.pointsForPosition(0);
        });
        assertEquals("Position must be greater than 0", exception.getMessage());
    }
    @Test void sameIdIsEqual(){
        ScoringSystem scoringSystem1 = new ScoringSystem(1, "Test", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        ScoringSystem scoringSystem2 = new ScoringSystem(1, "Test2", List.of(10, 8, 6, 4, 2), 5, 3, 3);
        assertTrue(scoringSystem1.equals(scoringSystem2));
    }
}
