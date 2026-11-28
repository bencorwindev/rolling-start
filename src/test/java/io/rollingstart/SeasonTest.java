package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class SeasonTest {
    // Series 1 has 3 races, series 2 has 2
    static Map<Long, List<Long>> calendars(){
        Map<Long, List<Long>> calendars = new LinkedHashMap<>();
        calendars.put(1L, List.of(10L, 11L, 12L));
        calendars.put(2L, List.of(10L, 13L));
        return calendars;
    }
    static Season season(){
        return new Season(0, 2026, calendars(),
            Map.of(100L, 1.8, 101L, 1.2),
            Map.of(200L, new TeamRatingSnapshot(1.5, new TrackAdjustments(0.1, -0.1))));
    }
    static SeriesStandings table(long driver, long team){
        return new SeriesStandings(List.of(new Standing(driver, 50), new Standing(driver + 1, 30)), List.of(new Standing(team, 80)));
    }
    static Map<Long, SeriesStandings> fullStandings(){
        return Map.of(1L, table(100, 200), 2L, table(300, 400));
    }

    @Nested
    class Calendars{
        @Test void roundCountIsLongestCalendar(){
            assertEquals(3, season().roundCount());
        }
        @Test void raceCount(){
            assertEquals(3, season().raceCount(1));
            assertEquals(2, season().raceCount(2));
        }
        @Test void trackForRound(){
            assertEquals(12, season().trackFor(1, 3).getAsLong());
            assertEquals(13, season().trackFor(2, 2).getAsLong());
        }
        @Test void noRaceInLaterRound(){
            assertTrue(season().trackFor(2, 3).isEmpty());
        }
        @Test void roundZero(){
            assertThrows(IllegalArgumentException.class, () -> season().trackFor(1, 0));
        }
        @Test void unknownSeries(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> season().calendarFor(9));
            assertEquals("Series 9 is not on the 2026 calendar", e.getMessage());
        }
        @Test void sameTrackTwiceAllowed(){
            Season season = new Season(0, 2026, Map.of(1L, List.of(10L, 10L)), Map.of(), Map.of());
            assertEquals(2, season.raceCount(1));
        }
        @Test void emptyCalendars(){
            assertThrows(IllegalArgumentException.class, () -> new Season(0, 2026, Map.of(), Map.of(), Map.of()));
            assertThrows(IllegalArgumentException.class, () -> new Season(0, 2026, null, Map.of(), Map.of()));
        }
        @Test void seriesWithoutRaces(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new Season(0, 2026, Map.of(1L, List.of()), Map.of(), Map.of()));
            assertEquals("Series 1 needs at least one race", e.getMessage());
        }
        @Test void nullTrack(){
            assertThrows(IllegalArgumentException.class, () -> new Season(0, 2026, Map.of(1L, Arrays.asList(10L, null)), Map.of(), Map.of()));
        }
        @Test void calendarsCopiedAndUnmodifiable(){
            Map<Long, List<Long>> calendars = calendars();
            Season season = new Season(0, 2026, calendars, Map.of(), Map.of());
            calendars.put(3L, List.of(1L));
            assertEquals(2, season.getCalendars().size());
            assertThrows(UnsupportedOperationException.class, () -> season.getCalendars().clear());
        }
        @Test void calendarOrderKept(){
            assertEquals(List.of(1L, 2L), List.copyOf(season().getCalendars().keySet()));
        }
    }

    @Nested
    class Ratings{
        @Test void snapshots(){
            Season season = season();
            assertEquals(1.8, season.startingDriverRating(100).getAsDouble());
            assertTrue(season.startingDriverRating(999).isEmpty());
            assertEquals(1.5, season.startingTeamRating(200).orElseThrow().rating());
            assertTrue(season.startingTeamRating(999).isEmpty());
        }
        @Test void driverRatingOutOfRange(){
            assertThrows(IllegalArgumentException.class, () -> new Season(0, 2026, calendars(), Map.of(1L, 2.6), Map.of()));
            assertThrows(IllegalArgumentException.class, () -> new Season(0, 2026, calendars(), Map.of(1L, 0.4), Map.of()));
        }
        @Test void nullRatingValues(){
            Map<Long, Double> ratings = new HashMap<>();
            ratings.put(1L, null);
            assertThrows(IllegalArgumentException.class, () -> new Season(0, 2026, calendars(), ratings, Map.of()));
            assertThrows(IllegalArgumentException.class, () -> new Season(0, 2026, calendars(), null, Map.of()));
        }
        @Test void teamSnapshotChecks(){
            assertThrows(IllegalArgumentException.class, () -> new TeamRatingSnapshot(2.6, new TrackAdjustments(0, 0)));
            assertThrows(IllegalArgumentException.class, () -> new TeamRatingSnapshot(1.5, null));
        }
        @Test void snapshotsUnmodifiable(){
            assertThrows(UnsupportedOperationException.class, () -> season().getDriverRatings().put(5L, 1.0));
        }
    }

    @Nested
    class Closing{
        @Test void openSeason(){
            Season season = season();
            assertFalse(season.isClosed());
            assertTrue(season.finalStandings(1).isEmpty());
        }
        @Test void close(){
            Season season = season();
            season.close(fullStandings());
            assertTrue(season.isClosed());
            assertEquals(100, season.finalStandings(1).orElseThrow().driverChampion());
            assertEquals(400, season.finalStandings(2).orElseThrow().teamChampion());
        }
        @Test void closeMissingSeries(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> season().close(Map.of(1L, table(100, 200))));
            assertEquals("Final standings must cover exactly the series on the calendar", e.getMessage());
        }
        @Test void closeExtraSeries(){
            assertThrows(IllegalArgumentException.class, () ->
                season().close(Map.of(1L, table(100, 200), 2L, table(300, 400), 3L, table(500, 600))));
        }
        @Test void closeTwice(){
            Season season = season();
            season.close(fullStandings());
            assertThrows(IllegalStateException.class, () -> season.close(fullStandings()));
        }
        @Test void standingsForUnknownSeries(){
            assertTrue(season().finalStandings(9).isEmpty());   // a series added later: no table, no error
        }
    }

    @Nested
    class Standings{
        @Test void positions(){
            SeriesStandings table = table(100, 200);
            assertEquals(1, table.driverPosition(100));
            assertEquals(2, table.driverPosition(101));
            assertEquals(0, table.driverPosition(999));
            assertEquals(1, table.teamPosition(200));
        }
        @Test void tiedPointsAllowed(){
            SeriesStandings table = new SeriesStandings(List.of(new Standing(1, 40), new Standing(2, 40)), List.of(new Standing(5, 80)));
            assertEquals(2, table.driverPosition(2));
        }
        @Test void pointsOrder(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeriesStandings(List.of(new Standing(1, 10), new Standing(2, 20)), List.of(new Standing(5, 30))));
            assertEquals("Driver standings must be in points order", e.getMessage());
        }
        @Test void duplicateTeam(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeriesStandings(List.of(new Standing(1, 10)), List.of(new Standing(5, 10), new Standing(5, 0))));
            assertEquals("Team 5 appears more than once", e.getMessage());
        }
        @Test void emptyTables(){
            assertThrows(IllegalArgumentException.class, () -> new SeriesStandings(List.of(), List.of(new Standing(5, 0))));
            assertThrows(IllegalArgumentException.class, () -> new SeriesStandings(List.of(new Standing(1, 0)), null));
        }
        @Test void negativePoints(){
            assertThrows(IllegalArgumentException.class, () -> new Standing(1, -1));
        }
    }

    @Nested
    class CalendarWeighting{
        // oval +0.2, street -0.1, road -0.1
        TrackAdjustments adjustments = new TrackAdjustments(0.2, -0.1);

        @Test void allOneType(){
            assertEquals(0.2, adjustments.calendarWeightedAdjustment(List.of(TrackType.OVAL, TrackType.OVAL)));
        }
        @Test void mixedCalendar(){
            // (0.2 + 0.2 - 0.1 - 0.1) / 4
            assertEquals(0.05, adjustments.calendarWeightedAdjustment(List.of(TrackType.OVAL, TrackType.OVAL, TrackType.ROAD, TrackType.STREET)));
        }
        @Test void balancedCalendarCancelsOut(){
            assertEquals(0.0, adjustments.calendarWeightedAdjustment(List.of(TrackType.OVAL, TrackType.ROAD, TrackType.STREET)));
        }
        @Test void emptyOrNullCalendar(){
            assertThrows(IllegalArgumentException.class, () -> adjustments.calendarWeightedAdjustment(List.of()));
            assertThrows(IllegalArgumentException.class, () -> adjustments.calendarWeightedAdjustment(Arrays.asList(TrackType.OVAL, null)));
        }
    }

    @Test void toStringContents(){
        Season season = season();
        assertEquals("Season 2026 (ID: 0, 2 series, 3 rounds)", season.toString());
        season.close(fullStandings());
        assertEquals("Season 2026 (ID: 0, 2 series, 3 rounds, closed)", season.toString());
    }
    @Test void equalityById(){
        Season other = new Season(0, 1999, Map.of(5L, List.of(1L)), Map.of(), Map.of());
        assertEquals(season(), other);
        assertEquals(season().hashCode(), other.hashCode());
        assertNotEquals(season(), new Season(1, 2026, calendars(), Map.of(), Map.of()));
    }
}
