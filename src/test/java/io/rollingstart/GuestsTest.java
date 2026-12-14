package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.MidSeasonEngine;
import io.rollingstart.engine.RaceSimulator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.2: guest entries. Formula races on weekends 1 and 4, Junior on 2 and 3; Junior's
// weekend-2 race is open to guests, so Formula teams (off that weekend) may enter.
public class GuestsTest {
    private static TestWorld world(Rules rules, int formulaMax){
        TestWorld w = formulaMax == 5 ? new TestWorld(rules) : TestWorld.beforeDrivers(rules, t -> t.world.changeTeamLimits(t.formula.getId(), 3, formulaMax));
        Series junior = w.addJunior();
        w.signFullGrid();
        w.signJuniorGrid();
        w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId(), w.road.getId()), junior.getId(), List.of(w.road.getId(), w.road.getId())),
            Map.of(), Map.of(w.formula.getId(), List.of(1, 4), junior.getId(), List.of(2, 3)),
            Map.of(junior.getId(), Set.of(2), w.formula.getId(), Set.of(4)));
        w.numberCars();
        w.world.startSeason();
        return w;
    }
    private static Rules guestChance(double chance){
        Rules d = Rules.defaults();
        MidSeasonRules m = d.midSeason();
        return new Rules(d.race(), d.timing(), new InjuryRules(0, 0, 0, 0), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(),
            d.career(), d.market(), d.economy(), d.academy(), new MidSeasonRules(0, m.noPipelineFactor(), m.dropAfterShare(), m.noDropFinalRounds(), chance, 0.5), d.carNumbers(), d.hallOfFame()).with(d.offers().withoutStaff());
    }
    private static long junior(TestWorld w){
        return w.world.team(w.t(3)).getSeriesId();
    }
    // Runs weekend 1 (Formula), then sets weekend 2's lineups
    private static void toWeekendTwo(TestWorld w){
        w.runRound();
        w.defaultLineups();
    }

    @Nested class Entering {
        @Test void aTeamWithTheWeekendOffEntersOneOfItsDrivers(){
            TestWorld w = world(guestChance(0), 5);
            toWeekendTwo(w);
            GuestEntry entry = w.world.addGuestEntry(junior(w), w.t(0), w.d(0));
            assertEquals(List.of(entry), w.world.guestEntries(junior(w), YEAR, 2));
            assertTrue(w.world.isGuest(w.d(0), YEAR, 2));
        }
        @Test void theRulesHold(){
            TestWorld w = world(guestChance(0), 5);
            toWeekendTwo(w);
            assertThrows(IllegalArgumentException.class, () -> w.world.addGuestEntry(junior(w), w.t(4), w.d(8)));   // already in Junior
            assertThrows(IllegalArgumentException.class, () -> w.world.addGuestEntry(junior(w), w.t(0), w.d(2)));   // not team 0's driver
            w.world.addGuestEntry(junior(w), w.t(0), w.d(0));
            Exception twice = assertThrows(IllegalArgumentException.class, () -> w.world.addGuestEntry(junior(w), w.t(0), w.d(1)));
            assertEquals("Team 0 already has a guest entry this round", twice.getMessage());
        }
        @Test void onlyRacesOpenToGuests(){
            TestWorld w = world(guestChance(0), 5);
            w.defaultLineups();   // weekend 1: Formula, not open
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addGuestEntry(w.formula.getId(), w.t(3), w.d(6)));
            assertEquals("Formula's race in round 1 isn't open to guests", e.getMessage());
        }
        @Test void theEngineRollsForEveryTeamOff(){
            TestWorld w = world(guestChance(1.0), 5);
            w.runRound();
            new MidSeasonEngine(new RandomDiceRoller(new Random(1))).prepareRound(w.world);
            assertEquals(3, w.world.guestEntries(junior(w), YEAR, 2).size());   // all three Formula teams, each with its best driver
            assertTrue(w.world.isGuest(w.d(0), YEAR, 2));
            assertTrue(w.world.isGuest(w.d(2), YEAR, 2));
        }
    }

    @Nested class Racing {
        @Test void guestsScoreForDriverAndTeam(){
            TestWorld w = world(guestChance(0), 5);
            toWeekendTwo(w);
            w.world.addGuestEntry(junior(w), w.t(0), w.d(0));
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(2))).runRace(w.world, junior(w));
            RaceEntry guest = result.getEntries().stream().filter(e -> e.driverId() == w.d(0)).findFirst().get();
            assertEquals(w.t(0), guest.teamId());
            int points = guest.points();
            assertEquals(points, w.world.liveDriverStandings(junior(w)).stream().filter(s -> s.id() == w.d(0)).findFirst().get().points());
            assertEquals(points, w.world.liveTeamStandings(junior(w)).stream().filter(s -> s.id() == w.t(0)).findFirst().get().points());
        }
        // Formula's normal grid is 3 teams × 2 cars; with Junior's three guests on weekend 4, three of nine miss out
        @Test void theSlowestAreBumpedBeyondTheNormalGrid(){
            TestWorld w = world(guestChance(1.0), 3);
            MidSeasonEngine engine = new MidSeasonEngine(new RandomDiceRoller(new Random(3)));
            RaceSimulator sim = new RaceSimulator(new RandomDiceRoller(new Random(4)));
            for(int weekend = 1; weekend <= 3; weekend++){
                engine.prepareRound(w.world);
                sim.runRound(w.world);
            }
            engine.prepareRound(w.world);
            assertEquals(3, w.world.guestEntries(w.formula.getId(), YEAR, 4).size());
            RaceResult result = sim.runRace(w.world, w.formula.getId());
            assertEquals(9, result.getEntries().size());
            List<RaceEntry> made = result.getEntries().stream().filter(e -> !w.world.getRules().race().isDnq(e.qualifyingRoll())).toList();
            long started = made.stream().filter(e -> e.gridPosition().isPresent()).count();
            assertEquals(Math.min(6, made.size()), started);   // the grid holds six
            double slowestIn = made.stream().filter(e -> e.gridPosition().isPresent()).mapToDouble(RaceEntry::qualifyingScore).min().getAsDouble();
            assertTrue(made.stream().filter(e -> e.gridPosition().isEmpty()).allMatch(e -> e.status() == FinishStatus.DNQ && e.qualifyingScore() <= slowestIn));
        }
    }

    @Nested class History {
        @Test void guestsAndOpenRacesSurviveASave(){
            TestWorld w = world(guestChance(0), 5);
            toWeekendTwo(w);
            w.world.addGuestEntry(junior(w), w.t(0), w.d(0));
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(1, loaded.guestEntries(junior(w), YEAR, 2).size());
            assertTrue(loaded.currentSeason().get().openToGuests(junior(w), 2));
            assertFalse(loaded.currentSeason().get().openToGuests(junior(w), 3));
        }
    }
}
