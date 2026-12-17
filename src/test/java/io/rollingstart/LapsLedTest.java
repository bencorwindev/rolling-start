package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.RaceSimulator;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.1: qualifying points for each grid position, and bonuses for leading a lap and for
// leading the most laps (IndyCar-style), counted from how the race unfolded
public class LapsLedTest {
    private static final List<Integer> RACE = List.of(50, 40, 35, 32, 30, 28);
    private static final List<Integer> QUALIFYING = List.of(5, 3, 1);

    private static TestWorld world(int led, int most){
        TestWorld w = new TestWorld();
        ScoringSystem indy = w.world.addScoringSystem("Indy", RACE, 1, 0, 0, List.of(), QUALIFYING, led, most);
        w.world.changeScoringSystem(w.formula.getId(), indy.getId());
        w.signFullGrid();
        w.start(1);
        w.defaultLineups();
        return w;
    }
    private static RaceResult race(TestWorld w, int seed){
        return new RaceSimulator(new RandomDiceRoller(new Random(seed))).runRace(w.world, w.formula.getId());
    }
    private static int base(RaceEntry e, ScoringSystem s){
        return (e.status().isClassified() ? s.pointsForPosition(e.position().getAsInt()) : 0) + (e.pole() ? s.getPoleBonus() : 0)
            + (e.gridPosition().isPresent() ? s.qualifyingPointsForGrid(e.gridPosition().getAsInt()) : 0);
    }

    @Test void everyLapHasOneLeaderAndTheBonusesFollow(){
        for(int seed = 1; seed <= 6; seed++){
            TestWorld w = world(1, 2);
            ScoringSystem s = w.world.scoringSystem(w.formula.getScoringSystemId());
            RaceResult result = race(w, seed);
            int total = 0, most = 0;
            for(RaceEntry e : result.carLeads()){
                assertEquals(e.gridPosition().isPresent(), e.lapsLed().isPresent());
                total += e.lapsLed().orElse(0);
                most = Math.max(most, e.lapsLed().orElse(0));
            }
            assertEquals(result.getTotalLaps(), total, "every lap someone led");
            for(RaceEntry e : result.getEntries()){
                int led = e.lapsLed().orElse(0);
                int bonus = e.status() == FinishStatus.DSQ || led == 0 ? 0 : 1 + (led == most ? 2 : 0);
                assertEquals(base(e, s) + bonus, e.points(), "driver " + e.driverId());
            }
        }
    }

    // A starter keeps its qualifying points when it retires (IMSA gives them to the whole grid)
    @Test void aRetiredStarterKeepsItsQualifyingPoints(){
        boolean seen = false;
        for(int seed = 1; seed <= 40 && !seen; seed++){
            TestWorld w = new TestWorld();
            ScoringSystem imsa = w.world.addScoringSystem("Whole grid", RACE, 0, 0, 0, List.of(), java.util.Collections.nCopies(40, 7), 0, 0);
            w.world.changeScoringSystem(w.formula.getId(), imsa.getId());
            w.signFullGrid();
            w.start(1);
            w.defaultLineups();
            RaceResult result = race(w, seed);
            for(RaceEntry e : result.getEntries())
                if(e.gridPosition().isPresent() && !e.status().isClassified()){
                    seen = true;
                    assertEquals(7, e.points(), "driver " + e.driverId());
                }
        }
        assertTrue(seen, "some starter retired unclassified");
    }

    @Test void qualifyingPointsWithoutLapsLedRecordNone(){
        TestWorld w = world(0, 0);
        RaceResult result = race(w, 3);
        assertTrue(result.getEntries().stream().allMatch(e -> e.lapsLed().isEmpty()));
        RaceEntry pole = result.getEntries().stream().filter(RaceEntry::pole).findFirst().orElseThrow();
        assertTrue(pole.points() >= 1 + 5, "pole bonus and P1 qualifying points");
    }

    @Test void worldChecksTheLapsLed(){
        List<RaceEntry> entries = race(world(1, 0), 4).getEntries();
        TestWorld fresh = world(1, 0);
        assertDoesNotThrow(() -> fresh.world.lapsLed(fresh.formula.getId(), entries, RaceConditions.CLEAR));

        List<RaceEntry> moved = new ArrayList<>(entries);
        int leader = -1, other = -1;
        for(int i = 0; i < moved.size(); i++){
            if(moved.get(i).lapsLed().orElse(0) > 1 && leader < 0) leader = i;
            else if(moved.get(i).lapsLed().isPresent() && moved.get(i).lapsLed().getAsInt() == 0 && moved.get(i).lapsCompleted().getAsInt() > 0 && other < 0) other = i;
        }
        RaceEntry a = moved.get(leader), b = moved.get(other);
        moved.set(leader, a.withLapsLed(OptionalInt.of(a.lapsLed().getAsInt() - 1), a.points()));
        moved.set(other, b.withLapsLed(OptionalInt.of(1), b.points() + 1));
        TestWorld again = world(1, 0);
        Exception e = assertThrows(IllegalArgumentException.class, () -> again.world.addRaceResult(again.formula.getId(), moved));
        assertTrue(e.getMessage().contains("laps led"), e.getMessage());

        TestWorld last = world(1, 0);
        assertDoesNotThrow(() -> last.world.addRaceResult(last.formula.getId(), entries));
    }

    @TempDir java.nio.file.Path dir;

    @Test void lapsLedAndTheSettingsSurviveASave() throws java.io.IOException {
        TestWorld w = world(1, 2);
        RaceResult result = race(w, 5);
        java.nio.file.Path file = dir.resolve("led.rollingstart");
        new JsonWorldStore().save(w.world, file);
        World loaded = new JsonWorldStore().load(file);
        assertEquals(result.getEntries(), loaded.raceResult(result.getId()).getEntries());
        ScoringSystem s = loaded.scoringSystem(w.formula.getScoringSystemId());
        assertEquals(QUALIFYING, s.getQualifyingPoints());
        assertEquals(1, s.getLedLapBonus());
        assertEquals(2, s.getMostLapsLedBonus());
    }

    @Test void theSystemKeepsItsSettings(){
        TestWorld w = world(1, 2);
        ScoringSystem s = w.world.scoringSystem(w.formula.getScoringSystemId());
        assertEquals(QUALIFYING, s.getQualifyingPoints());
        assertEquals(0, s.qualifyingPointsForGrid(4));
        assertEquals(5 + 1 + 2, s.extraPoints(OptionalInt.of(1), OptionalInt.of(10), 10));
        assertEquals(1, s.extraPoints(OptionalInt.of(9), OptionalInt.of(3), 10));
        TestWorld setup = new TestWorld();
        assertThrows(IllegalArgumentException.class, () -> setup.world.addScoringSystem("Rising", RACE, 0, 0, 0, List.of(), List.of(1, 5), 0, 0));
        assertThrows(IllegalArgumentException.class, () -> setup.world.addScoringSystem("Negative", RACE, 0, 0, 0, List.of(), List.of(), -1, 0));
    }
}
