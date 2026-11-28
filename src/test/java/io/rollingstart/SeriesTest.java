package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

public class SeriesTest {
    private static Series valid(){
        return new Series(1, "Formula Series", 0, 1, 2, 8, 12, 0, RaceLength.laps(10));
    }

    @Test void validInputs(){
        Series series = valid();
        assertEquals(1, series.getId());
        assertEquals("Formula Series", series.getName());
        assertEquals(0, series.getPyramidId());
        assertEquals(1, series.getTier());
        assertEquals(2, series.getCarsPerTeam());
        assertEquals(8, series.getMinTeams());
        assertEquals(12, series.getMaxTeams());
        assertEquals(0, series.getScoringSystemId());
    }
    @Test void invalidNameEmpty(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Series(1, "", 0, 1, 2, 8, 12, 0, RaceLength.laps(10));
        });
        assertEquals("Name must not be empty", exception.getMessage());
    }
    @Test void invalidNameNull(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Series(1, null, 0, 1, 2, 8, 12, 0, RaceLength.laps(10));
        });
        assertEquals("Name must not be empty", exception.getMessage());
    }
    @Test void invalidTierZero(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Series(1, "Formula Series", 0, 0, 2, 8, 12, 0, RaceLength.laps(10));
        });
        assertEquals("Tier must be at least 1", exception.getMessage());
    }
    @Test void invalidTierNegative(){
        assertThrows(IllegalArgumentException.class, () -> {
            new Series(1, "Formula Series", 0, -1, 2, 8, 12, 0, RaceLength.laps(10));
        });
    }
    @Test void validLowerTier(){
        Series series = new Series(1, "Feeder Series", 0, 4, 2, 8, 12, 0, RaceLength.laps(10));
        assertEquals(4, series.getTier());
        assertFalse(series.isTopTier());
    }
    @Test void topTier(){
        assertTrue(valid().isTopTier());
    }
    @Test void invalidCarsPerTeamZero(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Series(1, "Formula Series", 0, 1, 0, 8, 12, 0, RaceLength.laps(10));
        });
        assertEquals("Cars per team must be at least 1", exception.getMessage());
    }
    @Test void validSingleCarTeams(){
        assertDoesNotThrow(() -> new Series(1, "Formula Series", 0, 1, 1, 8, 12, 0, RaceLength.laps(10)));
    }
    @Test void invalidMinTeamsZero(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Series(1, "Formula Series", 0, 1, 2, 0, 12, 0, RaceLength.laps(10));
        });
        assertEquals("Minimum teams must be at least 1", exception.getMessage());
    }
    @Test void minTeamsBelowRulesFloorIsWorldsCheck(){
        // The Rules floor (3 by default) is checked by World, so old saves load after a rule change
        assertEquals(2, new Series(1, "Formula Series", 0, 1, 2, 2, 12, 0, RaceLength.laps(10)).getMinTeams());
    }
    @Test void invalidMaxTeamsBelowMin(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Series(1, "Formula Series", 0, 1, 2, 8, 7, 0, RaceLength.laps(10));
        });
        assertEquals("Maximum teams must be at least the minimum teams", exception.getMessage());
    }
    @Test void validMaxTeamsEqualToMin(){
        Series series = new Series(1, "Formula Series", 0, 1, 2, 8, 8, 0, RaceLength.laps(10));
        assertEquals(8, series.getMaxTeams());
    }
    @Test void changeScoringSystem(){
        Series series = valid();
        series.changeScoringSystem(5);
        assertEquals(5, series.getScoringSystemId());
    }
    @Test void seatsFor(){
        assertEquals(20, valid().seatsFor(10));
        assertEquals(0, valid().seatsFor(0));
    }
    @Test void seatsForNegative(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            valid().seatsFor(-1);
        });
        assertEquals("Team count must not be negative", exception.getMessage());
    }
    @Test void toStringContents(){
        assertEquals("Formula Series (ID: 1, Pyramid ID: 0, Tier: 1, Cars per team: 2, Teams: 8-12, Scoring system ID: 0, Race length: 10 laps)", valid().toString());
    }
    @Test void equalsAndHashCodeSameIdDifferentFields(){
        Series series1 = valid();
        Series series2 = new Series(1, "Other Series", 3, 2, 1, 4, 6, 2, RaceLength.laps(10));
        assertEquals(series1, series2);
        assertEquals(series1.hashCode(), series2.hashCode());
    }
    @Test void notEqualDifferentId(){
        Series series1 = valid();
        Series series2 = new Series(2, "Formula Series", 0, 1, 2, 8, 12, 0, RaceLength.laps(10));
        assertNotEquals(series1, series2);
    }
}
