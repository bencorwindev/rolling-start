package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.RaceConditions.Caution;
import io.rollingstart.RaceConditions.Sky;
import io.rollingstart.RaceConditions.Spell;
import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.TyreEngine;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0: weather, safety cars and red flags
public class RaceConditionsTest {
    private static final Rules RULES = Rules.defaults();
    private static final TyreSupply TYRES = new TyreSupply("Okafor", List.of(new TyreSupply.TyreType("Soft", 80, 0), new TyreSupply.TyreType("Hard", 170, 0.005),
        new TyreSupply.TyreType("Intermediate", 120, 0, 1), new TyreSupply.TyreType("Wet", 120, 0, 2)));

    private static RaceConditions cautions(Caution... list){
        return new RaceConditions(List.of(), false, List.of(list));
    }
    private static RaceConditions weather(Spell... list){
        return new RaceConditions(List.of(list), false, List.of());
    }
    private static RaceRun.Car car(double effective, double wetSkill, int roll, int restarts){
        return new RaceRun.Car(effective, wetSkill, 0, 1, roll, List.of(), java.util.Collections.nCopies(restarts, 50));
    }

    @Nested class LapByLap {
        @Test void aPlainRaceComesOutTheSameAsBefore(){
            RaceStrategy strategy = new RaceStrategy(RULES.pit(), TYRES, 60, 5, 90_000, 0.11, 1.5);
            List<Stint> stints = List.of(new Stint(0, 22, 70, 23_100), new Stint(1, 38, 31, 0));
            double expected = RaceStrategy.raceScore(RULES.race(), strategy, stints, 55, true, 1.04, 3.1, 6.5);
            assertEquals(expected, RaceRun.scores(RULES, RaceConditions.CLEAR, strategy, 60, List.of(new RaceRun.Car(3.1, 0.2, 6.5, 1.04, 55, stints, List.of())))[0], 0.011);
            assertEquals(RaceStrategy.raceScore(RULES.race(), null, List.of(), 55, true, 1, 3.1, 6.5),
                RaceRun.scores(RULES, RaceConditions.CLEAR, null, 60, List.of(new RaceRun.Car(3.1, 0.2, 6.5, 1, 55, List.of(), List.of())))[0], 0.011);
        }
        @Test void aSafetyCarClosesTheFieldUp(){
            List<RaceRun.Car> cars = List.of(car(3.1, 0, 80, 0), car(3.0, 0, 40, 0)), again = List.of(car(3.1, 0, 80, 1), car(3.0, 0, 40, 1));
            double[] plain = RaceRun.scores(RULES, RaceConditions.CLEAR, null, 60, cars), late = RaceRun.scores(RULES, cautions(new Caution(50, 53, false, null)), null, 60, again);
            assertTrue(late[0] > late[1]);   // the order stays
            assertTrue((late[0] - late[1]) / late[0] < 0.45 * (plain[0] - plain[1]) / plain[0]);
        }
        @Test void aLappedCarStaysLapped(){
            double lap = 3.5 * 350.5 / (60 * 0.11);
            double[] scores = RaceRun.scores(RULES, cautions(new Caution(57, 60, false, null)), null, 60, List.of(car(3.5, 0, 50, 0), car(2.2, 0, 50, 0)));
            assertTrue(scores[0] - scores[1] >= 2 * lap, scores[0] - scores[1] + " against a lap of " + lap);
        }
        @Test void rainSuitsSomeDrivers(){
            List<RaceRun.Car> cars = List.of(car(3.0, 0.2, 50, 0), car(3.1, -0.2, 50, 0));
            double[] dry = RaceRun.scores(RULES, RaceConditions.CLEAR, null, 60, cars), wet = RaceRun.scores(RULES, weather(new Spell(1, Sky.WET)), null, 60, cars);
            assertTrue(dry[0] < dry[1]);
            assertTrue(wet[0] > wet[1]);
        }
        @Test void theWrongTyresAreSlow(){
            RaceStrategy strategy = new RaceStrategy(RULES.pit(), TYRES, 60, 5, 90_000, 0.11, 1.5);
            RaceConditions rain = weather(new Spell(1, Sky.DRY), new Spell(21, Sky.WET));
            RaceRun.Car changed = new RaceRun.Car(3, 0, 0, 1, 50, List.of(new Stint(0, 21, 50, 23_000), new Stint(3, 39, 50, 0)), List.of());
            RaceRun.Car late = new RaceRun.Car(3, 0, 0, 1, 50, List.of(new Stint(0, 26, 50, 23_000), new Stint(3, 34, 50, 0)), List.of());
            RaceRun.Car stayed = new RaceRun.Car(3, 0, 0, 1, 50, List.of(new Stint(0, 30, 50, 23_000), new Stint(1, 30, 50, 0)), List.of());
            double[] scores = RaceRun.scores(RULES, rain, strategy, 60, List.of(changed, late, stayed));
            assertTrue(scores[0] > scores[1] && scores[1] > scores[2]);
        }
    }

    @Nested class Conditions {
        @Test void theyAreChecked(){
            assertThrows(IllegalArgumentException.class, () -> weather(new Spell(2, Sky.WET)));
            assertThrows(IllegalArgumentException.class, () -> weather(new Spell(1, Sky.DRY)));
            assertThrows(IllegalArgumentException.class, () -> weather(new Spell(1, Sky.WET), new Spell(5, Sky.WET)));
            assertThrows(IllegalArgumentException.class, () -> cautions(new Caution(5, 9, false, null), new Caution(9, 12, false, null)));
            assertThrows(IllegalArgumentException.class, () -> cautions(new Caution(5, 6, true, null)));
            assertFalse(cautions(new Caution(5, 9, false, null)).fits(8));
        }
        @Test void anotherClassSeesTheSameRace(){
            RaceConditions race = new RaceConditions(List.of(new Spell(1, Sky.DRY), new Spell(51, Sky.DAMP)), false, List.of(new Caution(10, 13, false, 3L), new Caution(99, 100, false, null)));
            RaceConditions slower = race.scaled(100, 90);
            assertTrue(slower.fits(90));
            assertEquals(46, slower.weather().get(1).fromLap());
            assertEquals(new Caution(9, 12, false, 3L), slower.cautions().get(0));
            assertEquals(race, race.scaled(100, 100));
            for(int laps = 1; laps < 100; laps++)
                assertTrue(race.scaled(100, laps).fits(laps));
        }
        @Test void rainComesWithTheCountryUnlessSet(){
            TestWorld w = new TestWorld();
            assertEquals(0.18, w.road.getRainChance());
            Track layout = w.world.addLayout(w.road.getId(), "Short", TrackType.ROAD, 3000, Discipline.CAR);
            w.world.changeRainChance(w.road.getId(), 0.5);
            assertEquals(0.5, layout.getRainChance());
            w.world.changeRainChance(w.road.getId(), null);
            assertEquals(0.18, layout.getRainChance());
            assertThrows(IllegalArgumentException.class, () -> w.world.changeRainChance(w.road.getId(), 1.1));
        }
        @Test void everyDriverHasAWetSkill(){
            TestWorld w = new TestWorld();
            for(Driver d : w.drivers){
                assertTrue(Math.abs(d.getWetSkill()) <= 0.3);
                assertEquals(d.getWetSkill(), d.getWetSkill());
            }
            assertTrue(w.drivers.stream().map(Driver::getWetSkill).distinct().count() > 4);
        }
    }

    // Seasons with the real odds, rain at half of the road races
    private static World season(boolean pits, boolean safetyCars, int stages, long seed){
        return season(pits, safetyCars, stages, seed, false);
    }
    private static World season(boolean pits, boolean safetyCars, int stages, long seed, boolean oval){
        Rules d = Rules.defaults();
        TestWorld.keepRules = true;
        TestWorld w;
        try{ w = new TestWorld(d); }
        finally{ TestWorld.keepRules = false; }
        w.world.changeRainChance(w.road.getId(), 0.5);
        w.world.changeRainChance(w.oval.getId(), 0.5);
        w.world.changeStages(w.formula.getId(), stages);
        w.world.changeSafetyCars(w.formula.getId(), safetyCars);
        if(pits)
            new TyreEngine(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES).supply(w.world, w.formula.getId());
        w.signFullGrid();
        if(oval)
            w.startWith(java.util.Map.of(w.formula.getId(), java.util.Collections.nCopies(40, w.oval.getId())));
        else
            w.start(40);
        new SeasonRunner(new RandomDiceRoller(new Random(seed))).finishSeason(w.world);   // World checks every race
        return w.world;
    }

    @Nested class Racing {
        @TempDir Path dir;

        @Test void everyKindOfRaceRunsAndSaves() throws Exception {
            for(boolean pits : new boolean[]{false, true})
                for(int stages : new int[]{1, 3}){
                    World world = season(pits, true, stages, 7);
                    assertTrue(world.raceResults().stream().anyMatch(r -> r.getConditions().isWet()));
                    assertTrue(world.raceResults().stream().anyMatch(r -> !r.getConditions().cautions().isEmpty()));
                    for(RaceResult r : world.raceResults())
                        for(RaceEntry e : r.getEntries())
                            if(e.status() == FinishStatus.FINISHED)
                                assertEquals(r.getConditions().restarts(r.getTotalLaps()).size(), e.restartRolls().size());
                    Path file = dir.resolve("conditions.rollingstart");
                    new JsonWorldStore().save(world, file);
                    assertEquals(new Gson().toJson(world.toSave()), new Gson().toJson(new JsonWorldStore().load(file).toSave()));
                }
        }
        @Test void ovalsWaitForADryTrack(){
            World world = season(false, true, 1, 3, true);
            assertTrue(world.raceResults().stream().noneMatch(r -> r.getConditions().isWet()));
            assertTrue(world.raceResults().stream().anyMatch(r -> r.getConditions().rainDelayed()));
        }
        @Test void safetyCarsCanBeSwitchedOff(){
            World world = season(true, false, 1, 3);
            assertTrue(world.raceResults().stream().allMatch(r -> r.getConditions().cautions().isEmpty()));
            assertTrue(world.raceResults().stream().anyMatch(r -> r.getConditions().isWet()));
        }
        @Test void theRightTyresForTheRain(){
            World world = season(true, true, 1, 11);
            int wetStints = 0;
            for(RaceResult r : world.raceResults()){
                TyreSupply tyres = world.season(r.getSeason()).tyresFor(r.getSeriesId()).get();
                for(RaceEntry e : r.getEntries())
                    for(Stint s : e.stints()){
                        if(!r.getConditions().isWet())
                            assertEquals(0, tyres.types().get(s.tyre()).wetness());
                        wetStints += tyres.types().get(s.tyre()).wetness() > 0 ? 1 : 0;
                    }
                if(r.getConditions().isWet() && !e0(r).stints().isEmpty())
                    assertEquals(r.getConditions().skyOn(1).ordinal(), tyres.types().get(e0(r).stints().get(0).tyre()).wetness());
            }
            assertTrue(wetStints > 10);
        }
        private static RaceEntry e0(RaceResult r){
            return r.getEntries().get(0);
        }
        @Test void theWorldChecksTheScores(){
            World world = season(false, true, 1, 7);
            RaceResult race = world.raceResults().stream().filter(r -> !r.getConditions().restarts(r.getTotalLaps()).isEmpty()).findFirst().get();
            assertThrows(IllegalArgumentException.class, () -> new RaceResult(0, race.getSeason(), race.getRound(), race.getSeriesId(), race.getTrackId(), race.getScoringSystemId(), 3,
                List.of(), race.getEntries(), race.getConditions()));
        }
        @Test void classesShareTheRace(){
            TestWorld.keepRules = true;
            TestWorld w;
            try{ w = new TestWorld(Rules.defaults()); }
            finally{ TestWorld.keepRules = false; }
            w.world.changeRainChance(w.road.getId(), 0.5);
            Series junior = w.world.addClass(w.formula.getId(), "Fast", "Slow", 2, 3, 5, 0.13);
            for(int i = 0; i < 3; i++)
                w.teams.add(w.world.addStartingTeam("Slow " + i, junior.getId(), w.o(i), Nationality.GBR, 1.0, TestWorld.NEUTRAL));
            for(int i = 0; i < 6; i++)
                w.drivers.add(w.world.addDriver("Slow driver " + i, 2000, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.signFullGrid();
            w.signJuniorGrid();
            w.start(30);
            new SeasonRunner(new RandomDiceRoller(new Random(4))).finishSeason(w.world);
            int shared = 0;
            for(int round = 1; round <= 30; round++){
                RaceResult fast = w.world.resultOf(w.formula.getId(), TestWorld.YEAR, round).get(), slow = w.world.resultOf(junior.getId(), TestWorld.YEAR, round).get();
                assertTrue(slow.getTotalLaps() < fast.getTotalLaps());
                assertEquals(fast.getConditions().isWet(), slow.getConditions().isWet());
                assertEquals(fast.getConditions().cautions().size(), slow.getConditions().cautions().size());
                shared += fast.getConditions().isPlain() ? 0 : 1;
            }
            assertTrue(shared > 5);
        }
    }
}
