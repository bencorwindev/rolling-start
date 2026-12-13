package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.rollingstart.engine.MidSeasonEngine;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.0.3: reserves and call-ups. A team may not have as its reserve a driver racing for
// another organization in the same series, or in a more prestigious series at the same
// tier; a driver whose team races that round can only be called up within their own
// organization; and reserve deals breaking the rules (from older saves) are never used.
public class ReserveRulesTest {
    private static Rules noInjuries(){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), new InjuryRules(0, 0, 0, 0), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(),
            d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame());
    }
    private static Driver add(TestWorld w, String name, int born){
        Driver d = w.world.addDriver(name, born, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
        w.drivers.add(d);
        return d;
    }
    private static List<OptionalLong> seats(Long... drivers){
        return java.util.Arrays.stream(drivers).map(d -> d == null ? OptionalLong.empty() : OptionalLong.of(d)).toList();
    }
    private static List<OptionalLong> lineup(World world, long teamId, int round){
        return world.lineupOf(teamId, YEAR, round).get().getSeats();
    }

    // A second pyramid ("Stock", prestige 0.5) with a tier-1 "Cup" series of three teams
    // (teams 3-5), one car each
    private static Series addStock(TestWorld w){
        Pyramid stock = w.world.addPyramid("Stock", 0.5);
        Series cup = w.world.addSeries("Cup", stock.getID(), 1, 1, 3, 4, w.simple.getId(), RaceLength.laps(10));
        for(int i = 0; i < 3; i++){
            Organization owner = w.world.addOrganization("Stock Org " + i, ManagementStyle.NEUTRAL, 10_000_000);
            w.teams.add(w.world.addStartingTeam("Cup " + i, cup.getId(), owner.getId(), Nationality.USA, 1.3, TestWorld.NEUTRAL));
        }
        return cup;
    }

    @Nested class Signing {
        @Test void sameSeriesOnlyWithinOneOrganization(){
            TestWorld w = new TestWorld();
            w.signRace(w.d(2), w.t(1), 1);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signReserve(w.d(2), w.t(0)));
            assertEquals("Driver 2 can't be Team 0's reserve while racing for Team 1: same series, different organization", e.getMessage());

            TestWorld shared = TestWorld.sharedOrganization();
            shared.signRace(shared.d(2), shared.t(1), 1);
            assertDoesNotThrow(() -> shared.signReserve(shared.d(2), shared.t(0)));   // Red Bull may use a Racing Bulls driver
        }
        @Test void neverFromAMorePrestigiousSeriesAtTheSameTier(){
            TestWorld w = new TestWorld();
            addStock(w);
            w.signRace(w.d(0), w.t(0), 1);   // Formula (prestige 1.0)
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signReserve(w.d(0), w.t(3)));
            assertEquals("Driver 0 can't be Cup 0's reserve while racing in the more prestigious Formula", e.getMessage());
            w.signRace(w.d(1), w.t(3), 1);   // Cup (prestige 0.5)
            assertDoesNotThrow(() -> w.signReserve(w.d(1), w.t(0)));   // a Formula team may take a Cup driver
        }
        @Test void lowerTiersAndFreeAgentsStayOpen(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            w.signRace(w.d(6), w.t(3), 1);   // Junior is tier 2
            assertDoesNotThrow(() -> w.signReserve(w.d(6), w.t(1)));
            assertDoesNotThrow(() -> w.signReserve(w.d(7), w.t(2)));   // a free agent
            assertTrue(junior.getTier() > w.formula.getTier());
        }
        @Test void aRaceSeatMustFitTheReserveDealToo(){
            TestWorld w = new TestWorld();
            w.signReserve(w.d(2), w.t(0));   // a free agent, so far
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(2), w.t(1), 1));
            assertEquals("Driver 2 can't be Team 0's reserve while racing for Team 1: same series, different organization", e.getMessage());
            assertDoesNotThrow(() -> w.signRace(w.d(2), w.t(0), 1));   // racing for the same team is fine
        }
    }

    @Nested class CallUps {
        // An organization 0 academy driver races for team 1 (organization 1); team 0 loses a driver
        @Test void notFromAnotherOrganizationsRace(){
            TestWorld w = new TestWorld(noInjuries());
            Driver kid = add(w, "Kid", 2008);
            w.world.addAcademyContract(kid.getId(), w.o(0));
            w.signRace(w.d(0), w.t(0), 1);
            w.signRace(w.d(1), w.t(0), 1);
            w.signRace(kid.getId(), w.t(1), 1);
            w.signRace(w.d(3), w.t(1), 1);
            w.signRace(w.d(4), w.t(2), 1);
            w.signRace(w.d(5), w.t(2), 1);
            w.start(1);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            assertFalse(w.world.canStandIn(kid.getId(), w.t(0), YEAR, 1, false));
            new MidSeasonEngine(new RandomDiceRoller(new Random(1))).prepareRound(w.world);
            assertEquals(seats(null, w.d(1)), lineup(w.world, w.t(0), 1));   // runs one car rather than pull him from team 1
            assertEquals(seats(kid.getId(), w.d(3)), lineup(w.world, w.t(1), 1));
        }
        // 1.3.1: an organization 0 academy driver racing for team 0 in Formula (tier 1) can't
        // drop down to stand in at Junior 0 (tier 2, organization 0), though the call-up is in-house
        @Test void onlyWhereTheyCouldRace(){
            TestWorld w = new TestWorld(noInjuries());
            w.addJunior();
            Driver kid = add(w, "Kid", 2008);
            w.world.addAcademyContract(kid.getId(), w.o(0));
            w.signRace(kid.getId(), w.t(0), 1);
            w.signRace(w.d(1), w.t(0), 1);
            for(int i = 2; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.signJuniorGrid();
            w.start(1);
            w.world.addAbsence(w.d(6), OptionalLong.of(w.t(3)), YEAR, 1, AbsenceReason.INJURY);
            assertFalse(w.world.canStandIn(kid.getId(), w.t(3), YEAR, 1, false));
            new MidSeasonEngine(new RandomDiceRoller(new Random(1))).prepareRound(w.world);
            assertEquals(seats(null, w.d(7)), lineup(w.world, w.t(3), 1));
            assertEquals(seats(kid.getId(), w.d(1)), lineup(w.world, w.t(0), 1));
        }
        @Test void norByHand(){
            TestWorld w = new TestWorld(noInjuries());
            w.addJunior();
            Driver kid = add(w, "Kid", 2008);
            w.world.addAcademyContract(kid.getId(), w.o(0));
            w.signRace(kid.getId(), w.t(0), 1);
            w.signRace(w.d(1), w.t(0), 1);
            for(int i = 2; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.signJuniorGrid();
            w.start(1);
            w.world.addAbsence(w.d(6), OptionalLong.of(w.t(3)), YEAR, 1, AbsenceReason.INJURY);
            w.world.addAbsence(kid.getId(), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.CALL_UP);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(3), seats(kid.getId(), w.d(7)), w.t(0), seats(null, w.d(1)))));
            assertTrue(e.getMessage().contains("isn't eligible to race in Junior"), e.getMessage());
        }
        @Test void withinOneOrganizationTheChainStillWorks(){
            TestWorld w = TestWorld.sharedOrganization(noInjuries());
            Driver kid = add(w, "Kid", 2008);
            w.world.addAcademyContract(kid.getId(), w.o(0));
            w.signRace(w.d(0), w.t(0), 1);
            w.signRace(w.d(1), w.t(0), 1);
            w.signRace(kid.getId(), w.t(1), 1);
            w.signRace(w.d(3), w.t(1), 1);
            w.signRace(w.d(4), w.t(2), 1);
            w.signRace(w.d(5), w.t(2), 1);
            w.start(1);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            new MidSeasonEngine(new RandomDiceRoller(new Random(1))).prepareRound(w.world);
            assertEquals(seats(kid.getId(), w.d(1)), lineup(w.world, w.t(0), 1));   // the Lawson-for-Hadjar move
        }
        @Test void worldRefusesACrossOrganizationCallUp(){
            TestWorld w = new TestWorld(noInjuries());
            Driver kid = add(w, "Kid", 2008);
            w.world.addAcademyContract(kid.getId(), w.o(0));
            w.signRace(w.d(0), w.t(0), 1);
            w.signRace(w.d(1), w.t(0), 1);
            w.signRace(kid.getId(), w.t(1), 1);
            w.signRace(w.d(3), w.t(1), 1);
            w.signRace(w.d(4), w.t(2), 1);
            w.signRace(w.d(5), w.t(2), 1);
            w.start(1);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            w.world.addAbsence(kid.getId(), OptionalLong.of(w.t(1)), YEAR, 1, AbsenceReason.CALL_UP);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setLineups(Map.of(
                w.t(0), seats(kid.getId(), w.d(1)), w.t(1), seats(null, w.d(3)), w.t(2), seats(w.d(4), w.d(5)))));
            assertEquals("Driver " + kid.getId() + " races for team 1 this round, so only a team in the same organization can call them up", e.getMessage());
        }
    }

    @Nested class OlderSaves {
        // Driver 1 races in Formula (1.0, one race) and holds a Cup (0.5, two races) reserve deal the
        // rules now forbid, put there the way an older save would have it. In round 2 Formula
        // doesn't race, so driver 1 is free, but the deal still can't be used.
        @Test void dealsBreakingTheRulesAreNeverUsed(){
            TestWorld w = new TestWorld(noInjuries());
            addStock(w);
            Driver cupA = add(w, "Cup A", 2000);
            Driver cupB = add(w, "Cup B", 2000);
            Driver cupC = add(w, "Cup C", 2000);
            w.signFullGrid();
            w.signRace(cupA.getId(), w.t(3), 1);
            w.signRace(cupB.getId(), w.t(4), 1);
            w.signRace(cupC.getId(), w.t(5), 1);
            Driver holder = add(w, "Holder", 2000);
            w.signReserve(holder.getId(), w.t(3));   // a legal deal for a free agent...
            JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
            for(JsonElement c : root.getAsJsonArray("seatContracts")){
                JsonObject contract = c.getAsJsonObject();
                if(contract.get("driverId").getAsLong() == holder.getId())
                    contract.addProperty("driverId", w.d(1));   // ...moved onto a Formula driver, as an old save could hold
            }
            World world = World.restore(new Gson().fromJson(root, WorldSave.class));
            Map<Long, List<Long>> calendars = new java.util.LinkedHashMap<>();
            calendars.put(w.formula.getId(), List.of(w.road.getId()));
            calendars.put(world.team(w.t(3)).getSeriesId(), List.of(w.oval.getId(), w.oval.getId()));
            world.setCalendars(calendars);
            new io.rollingstart.engine.CarNumberEngine(new RandomDiceRoller(new Random(1))).assign(world);
            world.startSeason();
            MidSeasonEngine engine = new MidSeasonEngine(new RandomDiceRoller(new Random(2)));
            engine.prepareRound(world);
            new io.rollingstart.engine.RaceSimulator(new RandomDiceRoller(new Random(3))).runRound(world);
            world.addAbsence(cupA.getId(), OptionalLong.of(w.t(3)), YEAR, 2, AbsenceReason.INJURY);
            assertFalse(world.canStandIn(w.d(1), w.t(3), YEAR, 2, true));
            engine.prepareRound(world);
            assertEquals(seats((Long) null), lineup(world, w.t(3), 2));   // runs empty rather than use the old deal
        }
    }
}
