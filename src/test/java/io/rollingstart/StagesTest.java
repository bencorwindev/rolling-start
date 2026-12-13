package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.RaceSimulator;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.1: stages. A series split into equal stages awards stage points at each stage's end
// before the finish; each stage is rolled on its own, restarting from the previous
// stage's order with a grid bonus scaled up by √(total laps ÷ laps remaining).
public class StagesTest {
    static final List<Integer> STAGE_POINTS = List.of(10, 9, 8, 7, 6, 5, 4, 3, 2, 1);

    // Formula in three stages (60 laps: stages end on laps 20 and 40), scored with stage points
    private static TestWorld staged(Rules rules){
        TestWorld w = new TestWorld(rules);
        ScoringSystem stock = w.world.addScoringSystem("Stock", List.of(40, 35, 34, 33, 32, 31), 0, 0, 0, STAGE_POINTS);
        w.world.changeScoringSystem(w.formula.getId(), stock.getId());
        w.world.changeStages(w.formula.getId(), 3);
        w.signFullGrid();
        w.start(1);
        w.defaultLineups();
        return w;
    }
    private static TestWorld staged(){
        return staged(Rules.defaults());
    }

    // Many disqualifications and retirements: d100 1 DNS, 2-21 DSQ, 22-31 and 32-41 DNF, then finishing
    private static Rules rough(){
        Rules d = Rules.defaults();
        RaceRules race = new RaceRules(100, 0, 10.0, List.of(
            new RollRange(FinishStatus.DNS, 1, 1), new RollRange(FinishStatus.DSQ, 2, 21),
            new RollRange(FinishStatus.DNF_NOT_CLASSIFIED, 22, 31), new RollRange(FinishStatus.DNF_CLASSIFIED, 32, 41),
            new RollRange(FinishStatus.FINISHED, 42, 100)), 0, 25);
        return new Rules(race, d.timing(), new InjuryRules(0, 0, 0, 0), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(),
            d.career(), d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame());
    }

    @Nested class Splitting {
        @Test void equalStagesRoundedToWholeLaps(){
            assertEquals(List.of(20, 40), Series.stageEndLaps(3, 60));
            assertEquals(List.of(38), Series.stageEndLaps(2, 75));
            assertEquals(List.of(), Series.stageEndLaps(1, 60));
            assertEquals(List.of(1), Series.stageEndLaps(3, 2));   // too short for three
            assertEquals(List.of(), Series.stageEndLaps(3, 1));
        }
        @Test void theBonusGrowsAsTheLapsRunOut(){
            RaceRules rules = RaceRules.defaults();
            assertEquals(10.0, rules.stageBonusPercent(1, 10, 60, 60));
            assertEquals(12.25, rules.stageBonusPercent(1, 10, 60, 40));   // 10 × √1.5
            assertEquals(17.32, rules.stageBonusPercent(1, 10, 60, 20));   // 10 × √3
            assertEquals(0.0, rules.stageBonusPercent(10, 10, 60, 20));
            assertThrows(IllegalArgumentException.class, () -> rules.stageBonusPercent(1, 10, 60, 0));
        }
    }

    @Nested class Settings {
        // 1.3.1: up to 25, for Grand Tour-style races (21 stages and a prologue)
        @Test void aTwentyOneStageRaceRuns(){
            TestWorld w = new TestWorld();
            ScoringSystem tour = w.world.addScoringSystem("Tour", List.of(40, 35, 34, 33, 32, 31), 0, 0, 0, STAGE_POINTS);
            w.world.changeScoringSystem(w.formula.getId(), tour.getId());
            w.world.changeStages(w.formula.getId(), 21);
            w.signFullGrid();
            w.start(1);
            w.defaultLineups();
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(2))).runRace(w.world, w.formula.getId());
            assertEquals(20, result.getStageEndLaps().size());   // 60 laps: every stage at least two laps
            assertEquals(Series.stageEndLaps(21, 60), result.getStageEndLaps());
        }
        // 1.3.1: a refused setting used to leave the series added, so trying again said the
        // pyramid already had a tier-1 series
        @Test void aRefusedSettingAddsNoSeries(){
            TestWorld w = new TestWorld();
            Pyramid tour = w.world.addPyramid("Tour", 0.65);
            int before = w.world.allSeries().size();
            assertThrows(IllegalArgumentException.class, () -> w.world.addSeries("Tour de France", tour.getID(), 1, 2, 3, 5, w.simple.getId(), RaceLength.laps(21),
                26, null, null, Discipline.CAR));
            assertThrows(IllegalArgumentException.class, () -> w.world.addSeries("Tour de France", tour.getID(), 1, 2, 3, 5, w.simple.getId(), RaceLength.laps(21),
                21, null, 1.5, Discipline.CAR));
            assertEquals(before, w.world.allSeries().size());
            Series added = w.world.addSeries("Tour de France", tour.getID(), 1, 2, 3, 5, w.simple.getId(), RaceLength.laps(21), 21, null, 0.25, Discipline.MOTORBIKE);
            assertEquals(21, added.getStages());
            assertEquals(0.25, added.getSpecShare().get());
            assertEquals(Discipline.MOTORBIKE, added.getDiscipline());
        }
        @Test void stagesAreASeriesSettingFromOneToTwentyFive(){
            TestWorld w = new TestWorld();
            assertEquals(1, w.formula.getStages());
            w.world.changeStages(w.formula.getId(), 3);
            assertEquals(3, w.formula.getStages());
            assertThrows(IllegalArgumentException.class, () -> w.world.changeStages(w.formula.getId(), 0));
            assertThrows(IllegalArgumentException.class, () -> w.world.changeStages(w.formula.getId(), 26));
        }
        @Test void notDuringASeason(){
            TestWorld w = staged();
            assertThrows(IllegalStateException.class, () -> w.world.changeStages(w.formula.getId(), 2));
        }
        @Test void stagePointsDescendLikeRacePoints(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addScoringSystem("Odd", List.of(10, 5), 0, 0, 0, List.of(1, 2)));
            assertEquals("Stage points must be in descending order", e.getMessage());
            assertEquals(List.of(), w.simple.getStagePoints());
            assertEquals(0, w.world.addScoringSystem("Short", List.of(10), 0, 0, 0, List.of(3)).stagePointsForPosition(2));
        }
    }

    @Nested class Racing {
        @Test void aStagedRaceStoresEveryStage(){
            TestWorld w = staged();
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(1))).runRace(w.world, w.formula.getId());
            assertEquals(List.of(20, 40), result.getStageEndLaps());
            assertEquals(2, result.stageWinners().size());
            assertTrue(result.stageWinners().stream().allMatch(java.util.Optional::isPresent));
            ScoringSystem stock = w.world.scoringSystem(w.formula.getScoringSystemId());
            for(RaceEntry e : result.getEntries()){
                if(e.status() == FinishStatus.DNQ)
                    continue;
                assertEquals(2, e.stageRolls().size());
                int stagePoints = 0;
                for(int k = 0; k < 2; k++)
                    if(e.stagePositions().get(k) > 0)
                        stagePoints += STAGE_POINTS.get(e.stagePositions().get(k) - 1);
                if(e.status() != FinishStatus.DSQ)
                    assertEquals(stagePoints, e.stagePoints());
                int racePoints = e.status().isClassified() ? stock.pointsForPosition(e.position().getAsInt()) : 0;
                assertEquals(racePoints + e.stagePoints(), e.points());
            }
        }
        // The run to the finish starts from the last stage's order
        @Test void theFinishRestartsFromTheLastStage(){
            TestWorld w = staged();
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(2))).runRace(w.world, w.formula.getId());
            int classified = (int) result.getEntries().stream().filter(e -> e.stagePositions().size() == 2 && e.stagePositions().get(1) > 0).count();
            for(RaceEntry e : result.getEntries()){
                if(e.gridPosition().isEmpty())
                    continue;
                int last = e.stagePositions().get(1);
                double expected = last == 0 ? 0 : RaceRules.defaults().stageBonusPercent(last, classified, 60, 20);
                assertEquals(expected, e.gridBonusPercent().getAsDouble(), 1e-9);
            }
        }
        // Retirements, disqualifications and DNSs across many races: World accepts every one,
        // nobody scores in a stage they weren't running at the end of, and the disqualified score nothing
        @Test void roughRacesStayValid(){
            int disqualified = 0, earlyRetirements = 0;
            for(int seed = 0; seed < 40; seed++){
                TestWorld w = staged(rough());
                RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(seed))).runRace(w.world, w.formula.getId());
                for(RaceEntry e : result.getEntries()){
                    if(e.status() == FinishStatus.DSQ){
                        disqualified++;
                        assertEquals(0, e.stagePoints());
                        assertEquals(0, e.points());
                    }
                    if(e.status() == FinishStatus.DNS)
                        assertEquals(List.of(0, 0), e.stagePositions());
                    if(e.status() == FinishStatus.DNF_NOT_CLASSIFIED && e.lapsCompleted().getAsInt() < 20){
                        earlyRetirements++;
                        assertEquals(List.of(0, 0), e.stagePositions());
                        assertEquals(0, e.points());
                    }
                }
            }
            assertTrue(disqualified > 0 && earlyRetirements > 0, disqualified + " DSQ, " + earlyRetirements + " early retirements");
        }
        @Test void aSeriesWithoutStagesIsUnchanged(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.defaultLineups();
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(1))).runRace(w.world, w.formula.getId());
            assertEquals(List.of(), result.getStageEndLaps());
            assertTrue(result.getEntries().stream().allMatch(e -> e.stageRolls().isEmpty() && e.stagePoints() == 0));
        }
    }

    // World checks a staged result itself: the same race handed over with one thing changed is refused
    @Nested class WorldChecks {
        private List<RaceEntry> simulated(int seed){
            TestWorld w = staged();
            return new RaceSimulator(new RandomDiceRoller(new Random(seed))).runRace(w.world, w.formula.getId()).getEntries();
        }
        private static RaceEntry with(RaceEntry e, List<Integer> positions, int stagePoints, int points, double gridBonus, double raceScore){
            return new RaceEntry(e.driverId(), e.teamId(), e.driverRating(), e.driverTrackAdjustment(), e.teamRating(), e.teamTrackAdjustment(),
                e.qualifyingRoll(), e.qualifyingScore(), e.gridPosition(), e.raceRoll(), java.util.OptionalDouble.of(gridBonus), java.util.OptionalDouble.of(raceScore),
                e.lapsCompleted(), e.raceTimeMillis(), e.status(), e.position(), points, e.pole(), e.fastestLap(), e.stageRolls(), positions, stagePoints);
        }
        @Test void theUntouchedRaceIsAccepted(){
            List<RaceEntry> entries = simulated(3);
            TestWorld fresh = staged();
            assertDoesNotThrow(() -> fresh.world.addRaceResult(fresh.formula.getId(), entries));
        }
        @Test void wrongStagePointsAreRefused(){
            List<RaceEntry> entries = new ArrayList<>(simulated(3));
            RaceEntry first = entries.get(0);
            entries.set(0, with(first, first.stagePositions(), first.stagePoints() + 1, first.points() + 1, first.gridBonusPercent().getAsDouble(), first.raceScore().getAsDouble()));
            TestWorld fresh = staged();
            Exception e = assertThrows(IllegalArgumentException.class, () -> fresh.world.addRaceResult(fresh.formula.getId(), entries));
            assertTrue(e.getMessage().contains("stage points"), e.getMessage());
        }
        @Test void swappedStagePositionsAreRefused(){
            List<RaceEntry> entries = new ArrayList<>(simulated(3));
            int a = -1, b = -1;
            for(int i = 0; i < entries.size(); i++){
                int p = entries.get(i).stagePositions().isEmpty() ? 0 : entries.get(i).stagePositions().get(0);
                if(p == 1) a = i;
                if(p == 2) b = i;
            }
            RaceEntry first = entries.get(a), second = entries.get(b);
            List<Integer> firstSwapped = List.of(2, first.stagePositions().get(1));
            List<Integer> secondSwapped = List.of(1, second.stagePositions().get(1));
            entries.set(a, with(first, firstSwapped, first.stagePoints(), first.points(), first.gridBonusPercent().getAsDouble(), first.raceScore().getAsDouble()));
            entries.set(b, with(second, secondSwapped, second.stagePoints(), second.points(), second.gridBonusPercent().getAsDouble(), second.raceScore().getAsDouble()));
            TestWorld fresh = staged();
            assertThrows(IllegalArgumentException.class, () -> fresh.world.addRaceResult(fresh.formula.getId(), entries));
        }
    }

    @Nested class History {
        @Test void stagesSurviveASaveAndCountAsStageWins(){
            TestWorld w = staged();
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(4))).runRace(w.world, w.formula.getId());
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            RaceResult again = loaded.resultOf(w.formula.getId(), YEAR, 1).get();
            assertEquals(result.getStageEndLaps(), again.getStageEndLaps());
            assertEquals(result.getEntries(), again.getEntries());
            assertEquals(3, loaded.series(w.formula.getId()).getStages());
            assertEquals(STAGE_POINTS, loaded.scoringSystem(w.formula.getScoringSystemId()).getStagePoints());
            long winner = result.stageWinners().get(0).get().driverId();
            int wins = (int) result.stageWinners().stream().filter(x -> x.get().driverId() == winner).count();
            assertEquals(wins, w.world.careerStats(winner).stageWins());
        }
    }
}
