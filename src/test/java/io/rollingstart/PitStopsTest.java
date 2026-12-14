package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.RaceSimulator;
import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.TyreEngine;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0: races in stints on a series' own tyres, with pit stops
public class PitStopsTest {
    private static final TyreSupply TYRES = new TyreSupply("Okafor", List.of(new TyreSupply.TyreType("Soft", 80, 0),
        new TyreSupply.TyreType("Medium", 120, 0.004), new TyreSupply.TyreType("Hard", 170, 0.008)));
    private static final PitRules RULES = PitRules.defaults();

    private static RaceStrategy strategy(int laps){
        return new RaceStrategy(RULES, TYRES, laps, 5, 90_000, 0.11, 1.5);
    }

    private static TestWorld pitting(int stages, int races){
        TestWorld w = new TestWorld();
        w.world.changeStages(w.formula.getId(), stages);
        w.world.changeTyres(w.formula.getId(), TYRES);
        w.signFullGrid();
        w.start(races);
        return w;
    }

    @Nested class Costs {
        @Test void plansAreBestFirstAndSensible(){
            List<RaceStrategy.Plan> plans = strategy(60).plans();
            for(int i = 1; i < plans.size(); i++)
                assertTrue(plans.get(i - 1).loss() <= plans.get(i).loss());
            assertTrue(plans.get(0).stints() >= 2 && plans.get(0).stints() <= 4, "stints " + plans.get(0).stints());
            assertTrue(plans.get(1).loss() - plans.get(0).loss() < 0.004);   // there is something to choose between
        }
        @Test void aSlowStopCostsWhatItWouldOnTrack(){
            RaceStrategy s = strategy(60);
            List<Stint> quick = List.of(new Stint(1, 30, 50, 23_000), new Stint(1, 30, 50, 0)), slow = List.of(new Stint(1, 30, 50, 33_000), new Stint(1, 30, 50, 0));
            assertEquals(10.0 / (60 * 90) / 0.11, s.scoreFactor(quick, 1) - s.scoreFactor(slow, 1), 1e-9);
        }
        @Test void wornTyresAndWearCost(){
            RaceStrategy s = strategy(60);
            List<Stint> even = List.of(new Stint(1, 30, 50, 23_000), new Stint(1, 30, 50, 0)), uneven = List.of(new Stint(1, 10, 50, 23_000), new Stint(1, 50, 50, 0));
            assertTrue(s.scoreFactor(even, 1) > s.scoreFactor(uneven, 1));
            assertTrue(s.scoreFactor(even, 0.9) > s.scoreFactor(even, 1.1));
        }
        @Test void splittingARaceKeepsItsLuck(){
            Random random = new Random(3);
            double sum = 0, squares = 0;
            int n = 20_000;
            for(int i = 0; i < n; i++){
                double roll = RaceStrategy.paceRoll(List.of(new Stint(0, 15, random.nextInt(100) + 1, 1), new Stint(0, 20, random.nextInt(100) + 1, 1), new Stint(1, 25, random.nextInt(100) + 1, 0)), 100);
                sum += roll;
                squares += roll * roll;
            }
            double mean = sum / n;
            assertEquals(50.5, mean, 0.7);
            assertEquals(Math.sqrt(9999 / 12.0), Math.sqrt(squares / n - mean * mean), 0.6);
        }
        @Test void aShortRaceNeedsNoStop(){
            assertEquals(1, strategy(6).plans().get(0).stints());
            assertEquals(1, strategy(1).plans().get(0).stints());
        }
        @Test void aVeryLongRaceKeepsToTheMostStops(){
            assertTrue(strategy(1000).plans().get(0).stints() <= RULES.maxStops() + 1);
        }
        @Test void betterCrewsAreQuickerAndSafer(){
            assertTrue(RULES.stopSeconds(2.5, 1.5) < RULES.stopSeconds(1.5, 1.5));
            assertTrue(RULES.slowStopChance(2.5, 1.5) < RULES.slowStopChance(1.5, 1.5));
            assertTrue(RULES.tyreWear(2.5, 1.5) < 1);
        }
    }

    @Nested class Racing {
        @Test void everyStarterRunsStints(){
            TestWorld w = pitting(1, 12);
            new SeasonRunner(new RandomDiceRoller(new Random(4))).finishSeason(w.world);
            int retired = 0, stops = 0;
            for(RaceResult result : w.world.raceResults())
                for(RaceEntry e : result.getEntries()){
                    if(e.status() == FinishStatus.DNQ || e.status() == FinishStatus.DNS || e.lapsCompleted().getAsInt() == 0){
                        assertTrue(e.stints().isEmpty());
                        continue;
                    }
                    boolean whole = e.status() == FinishStatus.FINISHED || e.status() == FinishStatus.DSQ;
                    assertEquals(whole ? result.getTotalLaps() : e.lapsCompleted().getAsInt(), e.stints().stream().mapToInt(Stint::laps).sum());
                    stops += e.stops();
                    retired += whole ? 0 : 1;
                }
            assertTrue(stops > 0 && retired > 0);
        }
        @Test void stagesAndStopsGoTogether(){
            TestWorld w = pitting(3, 4);
            new SeasonRunner(new RandomDiceRoller(new Random(9))).finishSeason(w.world);
            assertTrue(w.world.raceResults().stream().allMatch(r -> r.getStageEndLaps().size() == 2 && r.getEntries().stream().anyMatch(e -> e.stops() > 0)));
        }
        @Test void noTyresNoStints(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.defaultLineups();
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(1))).runRace(w.world, w.formula.getId());
            assertTrue(result.getEntries().stream().allMatch(e -> e.stints().isEmpty()));
        }
        @Test void theWorldChecksTheStints(){
            TestWorld w = pitting(1, 2);
            w.defaultLineups();
            List<RaceEntry> entries = new RaceSimulator(new RandomDiceRoller(new Random(1))).runRace(w.world, w.formula.getId()).getEntries();
            TestWorld again = pitting(1, 2);
            again.defaultLineups();
            RaceEntry e = entries.get(0);
            assertThrows(IllegalArgumentException.class, () -> again.world.addRaceResult(again.formula.getId(), replaced(entries, withStints(e, List.of()))));
            Stint first = e.stints().get(0);
            List<Stint> longer = new java.util.ArrayList<>(e.stints());
            longer.set(0, new Stint(first.tyre(), first.laps(), first.roll(), first.stopMillis() + 30_000));
            assertThrows(IllegalArgumentException.class, () -> again.world.addRaceResult(again.formula.getId(), replaced(entries, withStints(e, longer))));
            longer.set(0, new Stint(7, first.laps(), first.roll(), first.stopMillis()));
            assertThrows(IllegalArgumentException.class, () -> again.world.addRaceResult(again.formula.getId(), replaced(entries, withStints(e, longer))));
            assertNotNull(again.world.addRaceResult(again.formula.getId(), entries));
        }
    }

    private static List<RaceEntry> replaced(List<RaceEntry> entries, RaceEntry first){
        List<RaceEntry> list = new java.util.ArrayList<>(entries);
        list.set(0, first);
        return list;
    }
    private static RaceEntry withStints(RaceEntry e, List<Stint> stints){
        return new RaceEntry(e.driverId(), e.teamId(), e.driverRating(), e.driverTrackAdjustment(), e.teamRating(), e.teamTrackAdjustment(), e.qualifyingRoll(), e.qualifyingScore(),
            e.gridPosition(), e.raceRoll(), e.gridBonusPercent(), e.raceScore(), e.lapsCompleted(), e.raceTimeMillis(), e.status(), e.position(), e.points(), e.pole(), e.fastestLap(),
            e.stageRolls(), e.stagePositions(), e.stagePoints(), e.car(), stints);
    }

    @Nested class Settings {
        @TempDir Path dir;

        @Test void theGameMakesUpASupplier(){
            TestWorld w = new TestWorld();
            TyreSupply tyres = new TyreEngine(new RandomDiceRoller(new Random(2)), TestWorld.NAMES).supply(w.world, w.formula.getId());
            assertEquals(tyres, w.formula.getTyres().get());
            assertFalse(tyres.supplier().isBlank());
        }
        @Test void suppliersHaveOneToSevenSlicksAndServeSeveralSeries(){
            java.util.Set<Long> counts = new java.util.TreeSet<>();
            int shared = 0, runs = 300;
            for(int seed = 0; seed < runs; seed++){
                World world = new World(Rules.defaults(), TestWorld.YEAR);
                long pyramid = world.addPyramid("Cars", 1).getID();
                long scoring = world.addScoringSystem("Points", List.of(3, 2, 1), 0, 0, 0).getId();
                Series sprint = world.addSeries("Sprint", pyramid, 1, 2, 3, 5, scoring, RaceLength.laps(30)), big = world.addSeries("Long", pyramid, 2, 2, 3, 5, scoring, RaceLength.laps(80));
                TyreEngine engine = new TyreEngine(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES);
                TyreSupply one = engine.supply(world, sprint.getId()), two = engine.supply(world, big.getId());
                List<TyreSupply.TyreType> slicks = one.types().stream().filter(t -> t.wetness() == 0).toList();
                counts.add((long) slicks.size());
                assertEquals(slicks.size() + 2, one.types().size());   // always an intermediate and a wet
                for(int i = 1; i < slicks.size(); i++)
                    assertTrue(slicks.get(i).lifeKm() > slicks.get(i - 1).lifeKm() && slicks.get(i).paceLoss() > slicks.get(i - 1).paceLoss());
                if(one.supplier().equals(two.supplier())){
                    shared++;
                    assertEquals(one.types().stream().map(t -> t.name() + t.paceLoss()).toList(), two.types().stream().map(t -> t.name() + t.paceLoss()).toList());
                    assertTrue(two.types().get(0).lifeKm() > one.types().get(0).lifeKm());   // longer races
                }
                TyreSupply again = engine.refit(world, sprint.getId());
                assertEquals(one.supplier(), again.supplier());
                assertEquals(one.types().stream().map(TyreSupply.TyreType::paceLoss).toList(), again.types().stream().map(TyreSupply.TyreType::paceLoss).toList());
            }
            assertEquals(java.util.Set.of(1L, 2L, 3L, 4L, 5L, 6L, 7L), counts);
            assertEquals(0.5, (double) shared / runs, 0.12);
        }
        @Test void aSupplierCanBePicked(){
            World world = new World(Rules.defaults(), TestWorld.YEAR);
            long pyramid = world.addPyramid("Cars", 1).getID();
            long scoring = world.addScoringSystem("Points", List.of(3, 2, 1), 0, 0, 0).getId();
            Series one = world.addSeries("One", pyramid, 1, 2, 3, 5, scoring, RaceLength.laps(30)), two = world.addSeries("Two", pyramid, 2, 2, 3, 5, scoring, RaceLength.laps(80));
            TyreEngine engine = new TyreEngine(new RandomDiceRoller(new Random(5)), TestWorld.NAMES);
            for(int n = 1; n <= 7; n++)
                assertEquals(n, engine.supplyNew(world, one.getId(), n).slicks());
            assertEquals(one.getTyres().get().supplier(), engine.supplyFrom(world, two.getId(), one.getTyres().get().supplier()).supplier());
            assertEquals(1, TyreEngine.suppliers(world).size());
            assertThrows(IllegalArgumentException.class, () -> engine.supplyNew(world, one.getId(), 8));
            assertThrows(IllegalArgumentException.class, () -> engine.supplyFrom(world, one.getId(), "Nobody"));
        }
        @Test void everyFinisherUsesTwoKindsWhenAskedTo(){
            TestWorld.keepRules = true;   // with rain and safety cars
            int dry = 0, rainy = 0, cautions = 0, one = 0;
            try {
                for(int seed = 1; seed <= 24; seed++){
                    TestWorld w = new TestWorld();
                    w.world.changeRaceLength(w.formula.getId(), seed % 4 == 0 ? RaceLength.laps(2 + seed % 3) : RaceLength.laps(20 + seed * 3));
                    boolean rule = seed % 6 != 0;
                    new TyreEngine(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES).supplyNew(w.world, w.formula.getId(), 2 + seed % 6, rule);
                    w.signFullGrid();
                    w.start(10);
                    new SeasonRunner(new RandomDiceRoller(new Random(seed))).finishSeason(w.world);
                    TyreSupply tyres = w.world.season(TestWorld.YEAR).tyresFor(w.formula.getId()).get();
                    for(RaceResult r : w.world.raceResults())
                        for(RaceEntry e : r.getEntries()){
                            if(e.status() != FinishStatus.FINISHED)
                                continue;
                            long kinds = e.stints().stream().map(s -> tyres.types().get(s.tyre()).kind()).filter(java.util.Objects::nonNull).distinct().count();
                            boolean wet = e.stints().stream().anyMatch(s -> tyres.types().get(s.tyre()).wetness() > 0);
                            if(!rule)
                                one += kinds == 1 && !wet ? 1 : 0;
                            else {
                                assertTrue(wet || kinds > 1);
                                dry += wet ? 0 : 1;
                                rainy += wet ? 1 : 0;
                                cautions += r.getConditions().cautions().isEmpty() ? 0 : 1;
                            }
                        }
                }
            } finally {
                TestWorld.keepRules = false;
            }
            assertTrue(dry > 0 && rainy > 0 && cautions > 0 && one > 0, dry + " " + rainy + " " + cautions + " " + one);
        }
        @Test void twoKindsNeedASupplierWithTwo(){
            TestWorld w = new TestWorld();
            TyreEngine engine = new TyreEngine(new RandomDiceRoller(new Random(3)), TestWorld.NAMES);
            assertThrows(IllegalArgumentException.class, () -> engine.supplyNew(w.world, w.formula.getId(), 1, true));
            assertEquals(TyreSupply.Kind.SOFT, new TyreSupply.TyreType("Hypersoft", 50, 0).kind());
            assertEquals(TyreSupply.Kind.HARD, new TyreSupply.TyreType("Superhard", 50, 0).kind());
            for(int i = 0; i < 60; i++)
                assertTrue(engine.supply(w.world, w.formula.getId(), true).hasTwoKinds());
            assertTrue(engine.refit(w.world, w.formula.getId()).twoTypes());
            TyreSupply rule = new TyreSupply("Okafor", List.of(new TyreSupply.TyreType("Soft", 80, 0), new TyreSupply.TyreType("Supersoft", 60, 0), new TyreSupply.TyreType("Hard", 170, 0.005), new TyreSupply.TyreType("Wet", 90, 0, 2)), true);
            assertFalse(rule.allows(List.of(new Stint(0, 5, 50, 1), new Stint(1, 5, 50, 0)), 10));   // two soft ones are one kind
            assertTrue(rule.allows(List.of(new Stint(0, 5, 50, 1), new Stint(2, 5, 50, 0)), 10));
            assertTrue(rule.allows(List.of(new Stint(0, 5, 50, 1), new Stint(3, 5, 50, 0)), 10));
        }
        @Test void noMoreThanSevenSlicks(){
            TyreSupply.TyreType slick = new TyreSupply.TyreType("Soft", 80, 0);
            assertEquals(7, new TyreSupply("Okafor", java.util.Collections.nCopies(7, slick)).types().size());
            assertThrows(IllegalArgumentException.class, () -> new TyreSupply("Okafor", java.util.Collections.nCopies(8, slick)));
            assertThrows(IllegalArgumentException.class, () -> new TyreSupply("Okafor", List.of(new TyreSupply.TyreType("Wet", 80, 0, 2))));
        }
        // A series added later takes a new ID when an earlier one goes, and kept only some settings before 2.0
        @Test void removingASeriesKeepsTheOthersSettings(){
            World world = new World(Rules.defaults(), TestWorld.YEAR);
            long pyramid = world.addPyramid("Bikes", 1).getID();
            long scoring = world.addScoringSystem("Points", List.of(3, 2, 1), 0, 0, 0).getId();
            long other = world.addPyramid("Other", 0.5).getID();
            Series gone = world.addSeries("Gone", other, 1, 2, 3, 5, scoring, RaceLength.laps(50));
            Series kept = world.addSeries("Kept", pyramid, 1, 2, 3, 5, scoring, RaceLength.laps(50), 2, null, 0.25, Discipline.MOTORBIKE);
            world.changeTyres(kept.getId(), TYRES);
            world.changeElectric(kept.getId(), true);
            world.removeSeries(gone.getId());
            Series now = world.allSeries().iterator().next();
            assertEquals("Kept", now.getName());
            assertEquals(0.25, now.getSpecShare().get());
            assertEquals(Discipline.MOTORBIKE, now.getDiscipline());
            assertEquals(TYRES, now.getTyres().get());
            assertTrue(now.isElectric());
            assertEquals(2, now.getStages());
        }
        @Test void aSeasonKeepsItsTyres(){
            TestWorld w = pitting(1, 1);
            assertThrows(IllegalStateException.class, () -> w.world.changeTyres(w.formula.getId(), null));
            assertEquals(TYRES, w.world.currentSeason().get().tyresFor(w.formula.getId()).get());
            assertTrue(w.world.strategyFor(w.formula.getId(), TestWorld.YEAR, 1).isPresent());
        }
        @Test void savedAndLoaded() throws Exception {
            TestWorld w = pitting(1, 4);
            new SeasonRunner(new RandomDiceRoller(new Random(6))).finishSeason(w.world);
            w.toStep(4);
            w.world.changeTyres(w.formula.getId(), null);   // off from next season; last season keeps its own
            Path file = dir.resolve("pits.rollingstart");
            new JsonWorldStore().save(w.world, file);
            World loaded = new JsonWorldStore().load(file);
            assertEquals(new Gson().toJson(w.world.toSave()), new Gson().toJson(loaded.toSave()));
            assertTrue(loaded.series(w.formula.getId()).getTyres().isEmpty());
            assertEquals(TYRES, loaded.season(TestWorld.YEAR).tyresFor(w.formula.getId()).get());
        }
    }
}
