package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.RaceSimulator;
import com.google.gson.Gson;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class RaceSimulatorTest {
    private static double[] halves(int count){
        double[] values = new double[count];
        java.util.Arrays.fill(values, 0.5);   // between(min, max) gives the midpoint: no variation
        return values;
    }

    // Basic world, full grid, one race (or more), lineups set for round 1.
    // Cars in order: drivers 0-5 with effective ratings 3.0, 2.9, 2.7, 2.6, 2.4, 2.3.
    private static TestWorld ready(TestWorld w, int races){
        w.signFullGrid();
        w.start(races);
        w.defaultLineups();
        return w;
    }

    private static List<Long> driverOrder(RaceResult result){
        return result.getEntries().stream().map(RaceEntry::driverId).toList();
    }

    @Nested class OneRaceStepByStep {
        // Qualifying 1/50/60/70/80/90: driver 0 is a DNQ; grid 5, 4, 3, 2, 1.
        // Race rolls (drivers 1-5): 100 finish, 1 DNS, 2 DSQ, 8 classified DNF, 50 finish.
        // Then one roll for the classified DNF's laps; timing fractions at the midpoint.
        private RaceResult race(FixedDiceRoller dice){
            TestWorld w = ready(new TestWorld(), 1);
            return new RaceSimulator(dice).runRace(w.world, w.formula.getId());
        }
        private FixedDiceRoller dice(){
            return new FixedDiceRoller().rolls(1, 50, 60, 70, 80, 90, 100, 1, 2, 8, 50, 2).fractions(halves(3));
        }
        @Test void usesExactlyTheExpectedDice(){
            FixedDiceRoller dice = dice();
            race(dice);
            assertTrue(dice.isUsedUp());
        }
        @Test void listingOrder(){
            RaceResult result = race(dice());
            assertEquals(List.of(1L, 5L, 4L, 2L, 0L, 3L), driverOrder(result));
            assertEquals(List.of(FinishStatus.FINISHED, FinishStatus.FINISHED, FinishStatus.DNF_CLASSIFIED, FinishStatus.DNS, FinishStatus.DNQ, FinishStatus.DSQ),
                result.getEntries().stream().map(RaceEntry::status).toList());
        }
        @Test void qualifyingAndGridBonus(){
            RaceResult result = race(dice());
            RaceEntry pole = result.entryFor(5).get();
            assertEquals(1, pole.gridPosition().getAsInt());
            assertEquals(10.0, pole.gridBonusPercent().getAsDouble());
            assertEquals(7.5, result.entryFor(4).get().gridBonusPercent().getAsDouble());
            assertEquals(0.0, result.entryFor(1).get().gridBonusPercent().getAsDouble());
            assertEquals(207.0, pole.qualifyingScore());
            assertTrue(result.entryFor(0).get().gridPosition().isEmpty());
        }
        @Test void scoresPositionsAndPoints(){
            RaceResult result = race(dice());
            assertEquals(126.5, result.entryFor(5).get().raceScore().getAsDouble());   // 50 x 2.3 x 1.10
            assertEquals(290.0, result.entryFor(1).get().raceScore().getAsDouble());
            assertEquals(List.of(10, 6, 4, 0, 0, 0), result.getEntries().stream().map(RaceEntry::points).toList());
            assertEquals(4, result.entryFor(2).get().position().getAsInt());           // DNS keeps a race position
            assertTrue(result.entryFor(3).get().position().isEmpty());                // DSQ has none
            assertEquals(5, result.poleSitter().get().driverId());
            assertEquals(1, result.fastestLapHolder().get().driverId());               // highest race roll
        }
        @Test void lapsAndTimes(){
            RaceResult result = race(dice());
            assertEquals(46, result.entryFor(4).get().lapsCompleted().getAsInt());      // classified DNF: laps 45-59, rolled 2
            assertEquals(0, result.entryFor(2).get().lapsCompleted().getAsInt());
            assertEquals(60, result.entryFor(3).get().lapsCompleted().getAsInt());
            long leader = result.entryFor(1).get().raceTimeMillis().getAsLong();
            assertEquals(5_142_857, leader);                                            // 60 laps of 5 km at 210 km/h
            // About 145 s behind over 60 laps of 85.7 s: a lap down
            assertEquals(1, result.lapsDown(result.entryFor(5).get()));
            assertEquals(59, result.entryFor(5).get().lapsCompleted().getAsInt());
        }
    }

    @Nested class Ties {
        @Test void qualifyingTieIsDrawn(){
            // Drivers 1 and 2 both rate 2.9 and both roll 50
            TestWorld w = ready(new TestWorld(Rules.defaults(), 1.5, 1.4, 1.5, 1.2, 1.1, 1.0), 1);
            FixedDiceRoller dice = new FixedDiceRoller().rolls(50, 50, 50, 50, 50, 50, 2, 50, 50, 50, 50, 50, 50).fractions(halves(11));
            RaceResult result = new RaceSimulator(dice).runRace(w.world, w.formula.getId());
            assertEquals(2, result.entryFor(2).get().gridPosition().getAsInt());
            assertEquals(3, result.entryFor(1).get().gridPosition().getAsInt());
            assertTrue(dice.isUsedUp());
        }
    }

    @Nested class Timing {
        @Test void farBackFinishersAreLapped(){
            TestWorld w = new TestWorld();
            w.world.changeRaceLength(w.formula.getId(), RaceLength.laps(60));
            ready(w, 1);
            FixedDiceRoller dice = new FixedDiceRoller().rolls(50, 50, 50, 50, 50, 50, 100, 50, 50, 50, 50, 11).fractions(halves(11));
            RaceResult result = new RaceSimulator(dice).runRace(w.world, w.formula.getId());
            RaceEntry last = result.entryFor(5).get();
            assertEquals(FinishStatus.FINISHED, last.status());
            assertEquals(2, result.lapsDown(last));
            assertEquals(0, result.lapsDown(result.winner().get()));
        }
        @Test void leaderTimeStaysNearTheAverage(){
            for(int seed = 0; seed < 20; seed++){
                TestWorld w = ready(new TestWorld(), 1);
                RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(seed))).runRace(w.world, w.formula.getId());
                if(result.winner().isEmpty() || result.winner().get().status() != FinishStatus.FINISHED)
                    continue;
                long leader = result.winner().get().raceTimeMillis().getAsLong();
                assertTrue(leader >= 5_142_857 * 0.98 && leader <= 5_142_857 * 1.02, "leader " + leader);
            }
        }
    }

    @Nested class Rounds {
        private TestWorld twoSeries(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            w.numberCars();
            w.world.startSeason(Map.of(w.formula.getId(), List.of(w.road.getId(), w.oval.getId()), junior.getId(), List.of(w.road.getId())));
            return w;
        }
        @Test void runRoundRacesEverySeriesWithARace(){
            TestWorld w = twoSeries();
            RaceSimulator simulator = new RaceSimulator(new RandomDiceRoller(new Random(1)));
            w.defaultLineups();
            assertEquals(2, simulator.runRound(w.world).size());
            w.defaultLineups();
            List<RaceResult> round2 = simulator.runRound(w.world);
            assertEquals(1, round2.size());
            assertEquals(w.formula.getId(), round2.get(0).getSeriesId());
            assertEquals(2, w.world.completedRounds());
        }
        @Test void seriesWithoutARaceIsRefused(){
            TestWorld w = twoSeries();
            RaceSimulator simulator = new RaceSimulator(new RandomDiceRoller(new Random(1)));
            w.defaultLineups();
            simulator.runRound(w.world);
            w.defaultLineups();
            long junior = w.teams.get(3).getSeriesId();
            Exception e = assertThrows(IllegalArgumentException.class, () -> simulator.runRace(w.world, junior));
            assertEquals("Junior has no race in round 2", e.getMessage());
        }
        @Test void needsLineups(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            Exception e = assertThrows(IllegalStateException.class, () -> new RaceSimulator(new RandomDiceRoller()).runRace(w.world, w.formula.getId()));
            assertEquals("Team 0 has no lineup for round 1", e.getMessage());
        }
        @Test void onlyDuringASeason(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> new RaceSimulator(new RandomDiceRoller()).runRound(w.world));
        }
        @Test void martinsvilleRace(){
            TestWorld w = new TestWorld();
            w.world.changeRaceLength(w.formula.getId(), RaceLength.distanceKm(300));
            Track martinsville = w.world.addTrack("Short Track", Nationality.USA, TrackType.OVAL, 847);
            w.signFullGrid();
            w.numberCars();
            w.world.startSeason(Map.of(w.formula.getId(), List.of(martinsville.getId())));
            w.defaultLineups();
            FixedDiceRoller dice = new FixedDiceRoller().rolls(50, 50, 50, 50, 50, 50, 100, 50, 50, 50, 50, 11).fractions(halves(11));
            RaceResult result = new RaceSimulator(dice).runRace(w.world, w.formula.getId());
            assertEquals(355, result.getTotalLaps());
            long leader = result.winner().get().raceTimeMillis().getAsLong();
            assertEquals(355 * 21.9, leader / 1000.0, 355 * 0.1);                   // about 2 h 10 min
            assertTrue(result.lapsDown(result.entryFor(5).get()) >= 14, "laps down " + result.lapsDown(result.entryFor(5).get()));
        }
        @Test void lowerTiersAreSlower(){
            TimingRules timing = TimingRules.defaults();
            assertTrue(timing.lapMillis(5000, TrackType.ROAD, 2) > timing.lapMillis(5000, TrackType.ROAD, 1));
        }
    }

    // Many random seasons across two series: every race the simulator produces must
    // pass World's validator, and the same seed must give the same results
    @Nested class Fuzz {
        private World season(long seed){
            TestWorld w = new TestWorld();
            w.world.changeScoringSystem(w.formula.getId(), w.bonus.getId());
            Series junior = w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            w.numberCars();
            w.world.startSeason(Map.of(w.formula.getId(), List.of(w.road.getId(), w.oval.getId(), w.road.getId(), w.road.getId()),
                junior.getId(), List.of(w.oval.getId(), w.road.getId(), w.road.getId())));
            RandomDiceRoller dice = new RandomDiceRoller(new Random(seed));
            RaceSimulator simulator = new RaceSimulator(dice);
            for(int round = 0; round < 4; round++){
                w.defaultLineups();
                simulator.runRound(w.world);
            }
            w.world.closeSeason(dice);
            return w.world;
        }
        @Test void everySimulatedRaceIsValid(){
            for(long seed = 0; seed < 150; seed++){
                long s = seed;
                World world = assertDoesNotThrow(() -> season(s), "seed " + seed);
                assertEquals(7, world.raceResults().size());
            }
        }
        @Test void sameSeedSameSeason(){
            Gson gson = new Gson();
            assertEquals(gson.toJson(season(42).toSave()), gson.toJson(season(42).toSave()));
            assertFalse(gson.toJson(season(42).toSave()).equals(gson.toJson(season(43).toSave())));
        }
        @Test void statusesFollowTheRollTable(){
            int[] counts = new int[FinishStatus.values().length];
            for(long seed = 0; seed < 60; seed++)
                for(RaceResult result : season(seed).raceResults())
                    for(RaceEntry entry : result.getEntries())
                        counts[entry.status().ordinal()]++;
            int total = java.util.Arrays.stream(counts).sum();
            double finished = (double) counts[FinishStatus.FINISHED.ordinal()] / total;
            assertTrue(finished > 0.84 && finished < 0.94, "finish share " + finished);   // 90% of race rolls x 99% qualify
            assertTrue(counts[FinishStatus.DNQ.ordinal()] > 0);
            assertTrue(Collections.min(List.of(counts[FinishStatus.DNS.ordinal()], counts[FinishStatus.DSQ.ordinal()])) > 0);
        }
    }
}
