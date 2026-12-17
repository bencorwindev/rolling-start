package io.rollingstart;

import static io.rollingstart.FinishStatus.*;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class RaceResultTest {
    // A driver who qualified. Position is filled in only for statuses that have one.
    static final int LAPS = 50;
    static final long WINNER_TIME = 5_400_000;   // 1h30m

    // Finishers run the full distance, 1 second apart per position; DNFs stop at lap 30
    static RaceEntry started(long driver, int grid, double qScore, double raceScore, FinishStatus status, int position, int points, boolean fastestLap){
        int laps = switch(status){
            case FINISHED, DSQ -> LAPS;
            case DNS -> 0;
            default -> 30;
        };
        OptionalLong time = status == FINISHED ? OptionalLong.of(WINNER_TIME + (position - 1) * 1000L) : OptionalLong.empty();
        return timed(driver, grid, qScore, raceScore, status, position, points, fastestLap, laps, time);
    }
    static RaceEntry timed(long driver, int grid, double qScore, double raceScore, FinishStatus status, int position, int points, boolean fastestLap, int laps, OptionalLong time){
        return new RaceEntry(driver, 100, 1.5, 0.1, 1.5, -0.1, 50, qScore,
            OptionalInt.of(grid), OptionalInt.of(50), OptionalDouble.of(0.0), OptionalDouble.of(raceScore),
            OptionalInt.of(laps), time,
            status, status.hasRacePosition() ? OptionalInt.of(position) : OptionalInt.empty(), points, grid == 1, fastestLap);
    }
    static RaceEntry dnq(long driver, double qScore){
        return new RaceEntry(driver, 100, 1.5, 0.0, 1.5, 0.0, 1, qScore,
            OptionalInt.empty(), OptionalInt.empty(), OptionalDouble.empty(), OptionalDouble.empty(),
            OptionalInt.empty(), OptionalLong.empty(),
            DNQ, OptionalInt.empty(), 0, false, false);
    }
    static RaceResult race(RaceEntry... entries){
        return new RaceResult(1, 2026, 3, 7, 8, 9, 50, Arrays.asList(entries));
    }

    // A race using every status in listing order
    static RaceResult fullRace(){
        return race(
            started(1, 2, 280, 300, FINISHED, 1, 25, false),
            started(2, 1, 290, 250, FINISHED, 2, 18 + 1, true),
            started(3, 4, 200, 240, DNF_CLASSIFIED, 3, 15, false),
            started(4, 3, 210, 100, DNF_NOT_CLASSIFIED, 4, 0, false),
            started(5, 5, 150, 90, DNS, 5, 0, false),
            dnq(6, 3),
            started(7, 6, 100, 200, DSQ, 0, 0, false));
    }

    @Nested
    class Entries{
        @Test void effectiveRating(){
            assertEquals(3.0, started(1, 1, 1, 1, FINISHED, 1, 0, false).effectiveRating());
        }
        @Test void dnqHasOnlyQualifying(){
            RaceEntry entry = dnq(6, 3);
            assertTrue(entry.gridPosition().isEmpty());
            assertTrue(entry.raceRoll().isEmpty());
            assertTrue(entry.raceScore().isEmpty());
            assertTrue(entry.position().isEmpty());
        }
        @Test void dnqWithGridRejected(){
            assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 1, 3,
                OptionalInt.of(5), OptionalInt.empty(), OptionalDouble.empty(), OptionalDouble.empty(), OptionalInt.empty(), OptionalLong.empty(), DNQ, OptionalInt.empty(), 0, false, false));
        }
        @Test void starterWithoutRaceRollRejected(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 50, 150,
                OptionalInt.of(2), OptionalInt.empty(), OptionalDouble.of(0), OptionalDouble.of(100), OptionalInt.of(50), OptionalLong.of(5_400_000), FINISHED, OptionalInt.of(1), 0, false, false));
            assertEquals("Grid position, race roll, grid bonus, race score and laps are required, except for DNQ, which has none", e.getMessage());
        }
        @Test void rollBounds(){
            assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 0, 0,
                OptionalInt.empty(), OptionalInt.empty(), OptionalDouble.empty(), OptionalDouble.empty(), OptionalInt.empty(), OptionalLong.empty(), DNQ, OptionalInt.empty(), 0, false, false));
            assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 50, 150,
                OptionalInt.of(2), OptionalInt.of(0), OptionalDouble.of(0), OptionalDouble.of(100), OptionalInt.of(50), OptionalLong.of(5_400_000), FINISHED, OptionalInt.of(1), 0, false, false));
        }
        @Test void ratingBounds(){
            assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 2.6, 0, 1.5, 0, 1, 3,
                OptionalInt.empty(), OptionalInt.empty(), OptionalDouble.empty(), OptionalDouble.empty(), OptionalInt.empty(), OptionalLong.empty(), DNQ, OptionalInt.empty(), 0, false, false));
            assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0.4, 1.5, 0, 1, 3,
                OptionalInt.empty(), OptionalInt.empty(), OptionalDouble.empty(), OptionalDouble.empty(), OptionalInt.empty(), OptionalLong.empty(), DNQ, OptionalInt.empty(), 0, false, false));
        }
        @Test void nullOptionalRejected(){
            assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 1, 3,
                null, OptionalInt.empty(), OptionalDouble.empty(), OptionalDouble.empty(), OptionalInt.empty(), OptionalLong.empty(), DNQ, OptionalInt.empty(), 0, false, false));
        }
        @Test void dsqWithPositionRejected(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 50, 150,
                OptionalInt.of(2), OptionalInt.of(2), OptionalDouble.of(0), OptionalDouble.of(100), OptionalInt.of(50), OptionalLong.empty(), DSQ, OptionalInt.of(3), 0, false, false));
            assertEquals("Disqualified cannot have a race position", e.getMessage());
        }
        @Test void dnsWithoutPositionRejected(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 50, 150,
                OptionalInt.of(2), OptionalInt.of(1), OptionalDouble.of(0), OptionalDouble.of(100), OptionalInt.of(0), OptionalLong.empty(), DNS, OptionalInt.empty(), 0, false, false));
            assertEquals("Did not start needs a race position", e.getMessage());
        }
        @Test void poleMustMatchGridOne(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 50, 150,
                OptionalInt.of(2), OptionalInt.of(50), OptionalDouble.of(0), OptionalDouble.of(100), OptionalInt.of(50), OptionalLong.of(5_400_000), FINISHED, OptionalInt.of(1), 0, true, false));
            assertEquals("Pole belongs exactly to the driver starting first on the grid", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 50, 150,
                OptionalInt.of(1), OptionalInt.of(50), OptionalDouble.of(0), OptionalDouble.of(100), OptionalInt.of(50), OptionalLong.of(5_400_000), FINISHED, OptionalInt.of(1), 0, false, false));
        }
        @Test void onlyStartersCanScoreUnclassified(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceEntry(1, 100, 1.5, 0, 1.5, 0, 50, 150,
                OptionalInt.empty(), OptionalInt.empty(), OptionalDouble.empty(), OptionalDouble.empty(), OptionalInt.empty(), OptionalLong.empty(),
                DNQ, OptionalInt.empty(), 2, false, false));
            assertEquals("Only classified drivers, starters with qualifying points or the pole sitter can score points", e.getMessage());
            assertDoesNotThrow(() -> started(1, 2, 100, 100, DNF_NOT_CLASSIFIED, 1, 2, false));   // 2.1: IMSA's qualifying points stay; World checks the sum
        }
        @Test void poleSitterKeepsBonusWhenNotClassified(){
            assertDoesNotThrow(() -> started(1, 1, 100, 100, DNS, 1, 1, false));
            assertDoesNotThrow(() -> started(1, 1, 100, 100, DSQ, 0, 1, false));
        }
        @Test void negativePointsRejected(){
            assertThrows(IllegalArgumentException.class, () -> started(1, 2, 100, 100, FINISHED, 1, -1, false));
        }
        @Test void fastestLapEligibility(){
            assertDoesNotThrow(() -> started(1, 2, 100, 100, DNF_CLASSIFIED, 1, 0, true));
            Exception e = assertThrows(IllegalArgumentException.class, () -> started(1, 2, 100, 100, DNF_NOT_CLASSIFIED, 1, 0, true));
            assertEquals("DNF (not classified) is not eligible for fastest lap", e.getMessage());
        }
    }

    @Nested
    class LapsAndTimes{
        @Test void totalLapsStored(){
            assertEquals(LAPS, fullRace().getTotalLaps());
        }
        @Test void totalLapsZero(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new RaceResult(1, 2026, 1, 7, 8, 9, 0, List.of(dnq(1, 1))));
            assertEquals("Total laps must be at least 1", e.getMessage());
        }
        @Test void lappedFinishers(){
            RaceResult result = race(
                timed(1, 1, 300, 300, FINISHED, 1, 25, false, LAPS, OptionalLong.of(WINNER_TIME)),
                timed(2, 2, 200, 200, FINISHED, 2, 18, false, LAPS - 1, OptionalLong.of(WINNER_TIME + 20_000)),
                timed(3, 3, 100, 100, FINISHED, 3, 15, false, LAPS - 2, OptionalLong.of(WINNER_TIME + 5_000)));
            assertEquals(0, result.lapsDown(result.getEntries().get(0)));
            assertEquals(1, result.lapsDown(result.getEntries().get(1)));
            assertEquals(2, result.lapsDown(result.getEntries().get(2)));
        }
        @Test void lapsDownForDnqRejected(){
            RaceResult result = fullRace();
            assertThrows(IllegalArgumentException.class, () -> result.lapsDown(result.entryFor(6).orElseThrow()));
        }
        @Test void leaderMustRunFullDistance(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                race(timed(1, 1, 300, 300, FINISHED, 1, 25, false, LAPS - 1, OptionalLong.of(WINNER_TIME))));
            assertEquals("The leader must complete the full race distance", e.getMessage());
        }
        @Test void moreThanDistanceRejected(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                race(timed(1, 1, 300, 300, FINISHED, 1, 25, false, LAPS + 1, OptionalLong.of(WINNER_TIME))));
            assertEquals("No driver can complete more than 50 laps", e.getMessage());
        }
        @Test void dnfFullDistanceRejected(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 300, 300, FINISHED, 1, 25, false),
                timed(2, 2, 200, 200, DNF_CLASSIFIED, 2, 18, false, LAPS, OptionalLong.empty())));
            assertEquals("A DNF cannot complete the full race distance", e.getMessage());
        }
        @Test void finishersByLaps(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 300, 300, FINISHED, 1, 25, false),
                timed(2, 2, 200, 200, FINISHED, 2, 18, false, LAPS - 1, OptionalLong.of(WINNER_TIME + 9_000)),
                timed(3, 3, 100, 100, FINISHED, 3, 15, false, LAPS, OptionalLong.of(WINNER_TIME + 10_000))));
            assertEquals("Finishers must be listed by laps completed", e.getMessage());
        }
        @Test void sameLapByTime(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                timed(1, 1, 300, 300, FINISHED, 1, 25, false, LAPS, OptionalLong.of(WINNER_TIME)),
                timed(2, 2, 200, 200, FINISHED, 2, 18, false, LAPS, OptionalLong.of(WINNER_TIME + 5_000)),
                timed(3, 3, 100, 100, FINISHED, 3, 15, false, LAPS, OptionalLong.of(WINNER_TIME + 4_000))));
            assertEquals("Finishers on the same lap must be listed by race time", e.getMessage());
        }
        @Test void identicalTimesAllowed(){
            assertDoesNotThrow(() -> race(
                timed(1, 1, 300, 300, FINISHED, 1, 25, false, LAPS, OptionalLong.of(WINNER_TIME)),
                timed(2, 2, 200, 200, FINISHED, 2, 18, false, LAPS, OptionalLong.of(WINNER_TIME))));
        }
        @Test void nobodyBeforeLeader(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                timed(1, 1, 300, 300, FINISHED, 1, 25, false, LAPS, OptionalLong.of(WINNER_TIME)),
                timed(2, 2, 200, 200, FINISHED, 2, 18, false, LAPS - 1, OptionalLong.of(WINNER_TIME - 1))));
            assertEquals("No finisher can take the flag before the leader", e.getMessage());
        }
        @Test void finisherNeedsTime(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                timed(1, 1, 300, 300, FINISHED, 1, 25, false, LAPS, OptionalLong.empty()));
            assertEquals("Race time is required for finishers and not allowed for anyone else", e.getMessage());
        }
        @Test void nonFinisherTimeRejected(){
            assertThrows(IllegalArgumentException.class, () ->
                timed(1, 2, 300, 300, DNF_CLASSIFIED, 1, 0, false, 30, OptionalLong.of(WINNER_TIME)));
        }
        @Test void zeroTimeRejected(){
            assertThrows(IllegalArgumentException.class, () ->
                timed(1, 1, 300, 300, FINISHED, 1, 25, false, LAPS, OptionalLong.of(0)));
        }
        @Test void dnsMustHaveZeroLaps(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                timed(1, 2, 300, 300, DNS, 1, 0, false, 3, OptionalLong.empty()));
            assertEquals("A driver who did not start completes no laps", e.getMessage());
        }
        @Test void finisherNeedsALap(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                timed(1, 1, 300, 300, FINISHED, 1, 25, false, 0, OptionalLong.of(WINNER_TIME)));
            assertEquals("A finisher must complete at least one lap", e.getMessage());
        }
        @Test void negativeLapsRejected(){
            assertThrows(IllegalArgumentException.class, () ->
                timed(1, 2, 300, 300, DNF_NOT_CLASSIFIED, 1, 0, false, -1, OptionalLong.empty()));
        }
        @Test void toStringIncludesLaps(){
            assertEquals("Race 1: series 7, 2026 round 3, track 8, 50 laps, 7 entries", fullRace().toString());
        }
    }

    @Nested
    class Results{
        @Test void fullRaceIsValid(){
            RaceResult result = fullRace();
            assertEquals(7, result.getEntries().size());
            assertEquals(1, result.winner().orElseThrow().driverId());
            assertEquals(2, result.poleSitter().orElseThrow().driverId());
            assertEquals(2, result.fastestLapHolder().orElseThrow().driverId());
            assertEquals(6, result.entryFor(6).orElseThrow().driverId());
            assertTrue(result.entryFor(99).isEmpty());
        }
        @Test void dsqBelowDnq(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 200, 300, FINISHED, 1, 25, false),
                started(2, 2, 100, 200, DSQ, 0, 0, false),
                dnq(3, 2)));
            assertEquals("Entries must be listed in finish status order", e.getMessage());
        }
        @Test void scoreOrderWithinStatus(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 200, 250, FINISHED, 1, 25, false),
                started(2, 2, 100, 300, FINISHED, 2, 18, false)));
            assertEquals("Entries with the same status must be listed by race score", e.getMessage());
        }
        @Test void equalScoresAllowed(){
            assertDoesNotThrow(() -> race(
                started(1, 1, 200, 250, FINISHED, 1, 25, false),
                started(2, 2, 100, 250, FINISHED, 2, 18, false)));
        }
        @Test void dnsNotOrderedByScore(){
            assertDoesNotThrow(() -> race(
                started(1, 1, 200, 250, FINISHED, 1, 25, false),
                started(2, 2, 100, 10, DNS, 2, 0, false),
                started(3, 3, 90, 99, DNS, 3, 0, false)));
        }
        @Test void positionGap(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 200, 300, FINISHED, 1, 25, false),
                started(2, 2, 100, 200, FINISHED, 3, 15, false)));
            assertEquals("Race positions must run from 1 without gaps or repeats", e.getMessage());
        }
        @Test void positionNotStartingAtOne(){
            assertThrows(IllegalArgumentException.class, () -> race(started(1, 1, 200, 300, FINISHED, 2, 25, false)));
        }
        @Test void gridGap(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 200, 300, FINISHED, 1, 25, false),
                started(2, 3, 100, 200, FINISHED, 2, 18, false)));
            assertEquals("Grid positions must run from 1 without gaps or repeats", e.getMessage());
        }
        @Test void gridOutOfQualifyingOrder(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 100, 300, FINISHED, 1, 25, false),
                started(2, 2, 200, 200, FINISHED, 2, 18, false)));
            assertEquals("Grid must be in qualifying score order", e.getMessage());
        }
        @Test void twoFastestLaps(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 200, 300, FINISHED, 1, 25, true),
                started(2, 2, 100, 200, FINISHED, 2, 18, true)));
            assertEquals("At most one driver can have fastest lap", e.getMessage());
        }
        @Test void noFastestLapHolder(){
            RaceResult result = race(started(1, 1, 200, 300, FINISHED, 1, 25, false));
            assertTrue(result.fastestLapHolder().isEmpty());
        }
        @Test void duplicateDriver(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race(
                started(1, 1, 200, 300, FINISHED, 1, 25, false),
                started(1, 2, 100, 200, FINISHED, 2, 18, false)));
            assertEquals("Driver 1 appears more than once", e.getMessage());
        }
        @Test void everyoneDnq(){
            RaceResult result = race(dnq(1, 3), dnq(2, 2));
            assertTrue(result.winner().isEmpty());
            assertTrue(result.poleSitter().isEmpty());
        }
        @Test void noClassifiedWinner(){
            RaceResult result = race(started(1, 1, 200, 50, DNF_NOT_CLASSIFIED, 1, 1, false));
            assertTrue(result.winner().isEmpty());
            assertEquals(1, result.poleSitter().orElseThrow().points());
        }
        @Test void roundZero(){
            assertThrows(IllegalArgumentException.class, () ->
                new RaceResult(1, 2026, 0, 7, 8, 9, 50, List.of(started(1, 1, 200, 300, FINISHED, 1, 25, false))));
        }
        @Test void emptyOrNullEntries(){
            assertThrows(IllegalArgumentException.class, () -> new RaceResult(1, 2026, 1, 7, 8, 9, 50, List.of()));
            assertThrows(IllegalArgumentException.class, () -> new RaceResult(1, 2026, 1, 7, 8, 9, 50, null));
            assertThrows(IllegalArgumentException.class, () -> new RaceResult(1, 2026, 1, 7, 8, 9, 50, Arrays.asList((RaceEntry) null)));
        }
        @Test void entriesCopiedAndUnmodifiable(){
            List<RaceEntry> entries = new ArrayList<>(List.of(started(1, 1, 200, 300, FINISHED, 1, 25, false)));
            RaceResult result = new RaceResult(1, 2026, 1, 7, 8, 9, 50, entries);
            entries.clear();
            assertEquals(1, result.getEntries().size());
            assertThrows(UnsupportedOperationException.class, () -> result.getEntries().clear());
        }
        @Test void storesIdentifiers(){
            RaceResult result = fullRace();
            assertEquals(2026, result.getSeason());
            assertEquals(3, result.getRound());
            assertEquals(7, result.getSeriesId());
            assertEquals(8, result.getTrackId());
            assertEquals(9, result.getScoringSystemId());
        }
        @Test void equalityById(){
            RaceResult other = new RaceResult(1, 2030, 9, 1, 1, 1, 50, List.of(dnq(5, 1)));
            assertEquals(fullRace(), other);
            assertEquals(fullRace().hashCode(), other.hashCode());
            assertNotEquals(fullRace(), new RaceResult(2, 2026, 3, 7, 8, 9, 50, List.of(dnq(5, 1))));
        }
    }
}
