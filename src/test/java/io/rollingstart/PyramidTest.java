package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;


public class PyramidTest {
    @Test void validInputs(){
        Pyramid formulaSeries = new Pyramid(1, "Formula Series", 1.0, RaceLength.laps(50));
        assertEquals("Formula Series", formulaSeries.getName());
        assertEquals(1.0, formulaSeries.getPrestige());
    }
    @Test void invalidName(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "", 1.0, RaceLength.laps(50));
        });
        assertEquals("Name must not be empty", exception.getMessage());
    }
    @Test void invalidPrestigeLow(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", 0.0, RaceLength.laps(50));
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage()); 
    }
    @Test void invalidPrestigeHigh(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", 1.5, RaceLength.laps(50));
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage());
    }
    @Test void invalidPrestigeNegative(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", -0.5, RaceLength.laps(50));
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage());
    }
    @Test void validPrestigeBoundaryLow(){
        Pyramid formulaSeries = new Pyramid(1, "Formula Series", 0.01, RaceLength.laps(50));
        assertEquals(0.01, formulaSeries.getPrestige());
    }
    @Test void validPrestigeBoundaryHigh(){
        Pyramid formulaSeries = new Pyramid(1, "Formula Series", 1.0, RaceLength.laps(50));
        assertEquals(1.0, formulaSeries.getPrestige());
    }
    @Test void invalidPrestigeRoundingLow(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", 0.004, RaceLength.laps(50));
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage());
    }
    @Test void invalidPrestigeRoundingHigh(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", 1.006, RaceLength.laps(50));
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage());
    }
    @Test void validPrestigeRoundingNonBoundary(){
        Pyramid formulaSeries = new Pyramid(1, "Formula Series", 0.555, RaceLength.laps(50));
        assertEquals(0.56, formulaSeries.getPrestige());
    }
    @Test void equalsAndHashCodeButDifferentName(){
        Pyramid formulaSeries1 = new Pyramid(1, "Formula Series", 0.555, RaceLength.laps(50));
        Pyramid formulaSeries2 = new Pyramid(1, "Formula Series 2", 0.555, RaceLength.laps(50));
        assertEquals(formulaSeries1, formulaSeries2);
        assertEquals(formulaSeries1.hashCode(), formulaSeries2.hashCode());
    }
    @Test void notEqualPyramid(){
        Pyramid formulaSeries1 = new Pyramid(1, "Formula Series", 0.555, RaceLength.laps(50));
        Pyramid formulaSeries2 = new Pyramid(2, "Formula Series 2", 0.555, RaceLength.laps(50));
        assertEquals(false, formulaSeries1.equals(formulaSeries2));
    }
    @Test void nullRaceLength(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Pyramid(1, "Formula Series", 1.0, null);
        });
        assertEquals("Race length must not be null", exception.getMessage());
    }
    @Test void changeRaceLength(){
        Pyramid pyramid = new Pyramid(1, "Formula Series", 1.0, RaceLength.laps(50));
        pyramid.changeRaceLength(RaceLength.distance(305_000));
        assertEquals(RaceLength.distance(305_000), pyramid.getRaceLength());
        assertThrows(IllegalArgumentException.class, () -> pyramid.changeRaceLength(null));
    }
    @Test void toStringContents(){
        assertEquals("Formula Series (ID: 1, Prestige: 1.0, Race length: 50 laps)", new Pyramid(1, "Formula Series", 1.0, RaceLength.laps(50)).toString());
    }
}
