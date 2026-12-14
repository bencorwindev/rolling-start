package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.EngineerEngine;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.SeasonRunner;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0: race engineers, one for every car
public class EngineersTest {
    private static EngineerEngine engine(int seed){
        return new EngineerEngine(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES);
    }
    private static Rules with(EngineerRules engineers){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(), d.market(), d.economy(),
            d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame(), d.car(), d.pit(), engineers);
    }
    // Everyone who can, does: drivers become engineers, engineers follow or quit
    private static EngineerRules eager(double follow, double quit, double former){
        return new EngineerRules(1.2, 0.6, 0.04, 0.02, 0.08, 50, 0.02, 0.3, former, former, 60, follow, 0, quit, 0.3, 0.3, 0.3, 4, 60, 70, 0.1, 0.05, 0.3);
    }
    private static Engineer add(TestWorld w, String name, double skill){
        return w.world.engineers().add(name, 1980, Nationality.GBR, Gender.FEMALE, skill, skill);
    }

    @Nested class Cars {
        @Test void everyCarHasOne(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            engine(1).arrange(w.world);
            Engineers e = w.world.engineers();
            for(Team team : w.teams){
                assertEquals(2, e.of(team.getId(), TestWorld.YEAR).size());
                List<Engineer> found = e.forCars(team.getId(), TestWorld.YEAR, w.world.raceDriversOf(team.getId(), TestWorld.YEAR, 1).stream().map(List::of).toList());
                assertEquals(2, found.stream().distinct().count());
                assertFalse(found.contains(null));
            }
            assertTrue(e.all().size() > 6);   // some wait for a seat
            assertTrue(e.all().stream().allMatch(x -> x.ageIn(TestWorld.YEAR) >= 24 && x.ageIn(TestWorld.YEAR) <= 60));
        }
        @Test void aStandInGetsTheCarsEngineer(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            Engineer one = add(w, "One", 2), two = add(w, "Two", 1);
            w.world.engineers().sign(one.getId(), w.t(0), TestWorld.YEAR);
            w.world.engineers().sign(two.getId(), w.t(0), TestWorld.YEAR);
            w.world.engineers().assign(List.of(new EngineerSeat(TestWorld.YEAR, one.getId(), w.t(0), w.d(0)), new EngineerSeat(TestWorld.YEAR, two.getId(), w.t(0), w.d(1))));
            assertEquals(List.of(one, two), w.world.engineers().forCars(w.t(0), TestWorld.YEAR, List.of(List.of(w.d(5)), List.of(w.d(1)))));
            assertEquals(List.of(two, one), w.world.engineers().forCars(w.t(0), TestWorld.YEAR, List.of(List.of(w.d(1)), List.of(w.d(0)))));
            assertEquals(Arrays.asList(null, null), w.world.engineers().forCars(w.t(1), TestWorld.YEAR, List.of(List.of(w.d(2)), List.of(w.d(3)))));
            assertEquals(1.5, w.world.engineers().strategy(null, List.of(w.d(2)), TestWorld.YEAR));
        }
        @Test void contractsAreChecked(){
            TestWorld w = new TestWorld();
            Engineers e = w.world.engineers();
            Engineer one = add(w, "One", 2);
            for(int i = 0; i < 2; i++)
                e.sign(add(w, "Extra " + i, 1).getId(), w.t(0), TestWorld.YEAR);
            assertThrows(IllegalStateException.class, () -> e.sign(one.getId(), w.t(0), TestWorld.YEAR));   // every car has one
            e.sign(one.getId(), w.t(1), TestWorld.YEAR + 1);
            assertThrows(IllegalStateException.class, () -> e.sign(one.getId(), w.t(2), TestWorld.YEAR));
            assertThrows(IllegalStateException.class, () -> e.end(one.getId(), EngineerContract.End.NO_CAR));   // only just signed
            assertThrows(IllegalStateException.class, () -> e.addFormerDriver(w.d(0), 1, 1));   // still racing
            assertThrows(IllegalArgumentException.class, () -> e.assign(List.of(new EngineerSeat(TestWorld.YEAR, one.getId(), w.t(0), null))));
            w.signFullGrid();
            w.start(1);
            assertThrows(IllegalStateException.class, () -> add(w, "Late", 1));
        }
        @Test void timeTogetherHelps(){
            EngineerRules rules = EngineerRules.defaults();
            assertEquals(0, rules.partnershipBonus(0));
            assertEquals(0, rules.partnershipBonus(1));
            assertEquals(0.1, rules.partnershipBonus(3), 1e-9);
            assertEquals(0.3, rules.partnershipBonus(20));
        }
    }

    // One season run, with engineers; then the offseason up to step 11 with driver 0 going to
    // `next` (a team, or -1 to leave the sport)
    private static TestWorld afterDriverZeroGoesTo(int next, EngineerRules rules, int seasons){
        TestWorld w = new TestWorld(with(rules));
        for(int i = 0; i < 2; i++)
            w.drivers.add(w.world.addDriver("Sub " + i, 1990, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
        w.signFullGrid();
        for(int i = 0; i < 6; i++)
            w.world.engineers().sign(add(w, "Engineer " + i, 1.5).getId(), w.t(i / 2), TestWorld.YEAR + seasons - 1);
        w.world.engineers().assign(java.util.stream.IntStream.range(0, 6).mapToObj(i -> new EngineerSeat(TestWorld.YEAR, i, w.t(i / 2), w.d(i))).toList());
        w.start(1);
        new SeasonRunner(new RandomDiceRoller(new Random(1))).finishSeason(w.world);
        w.toStep(3);
        if(next < 0)
            w.world.retireDriver(w.d(0));
        w.toStep(10);
        w.signRace(w.d(next == 1 ? 2 : 6), w.t(0), 1);
        w.signRace(w.d(1), w.t(0), 1);
        w.signRace(w.d(next == 1 ? 0 : 2), w.t(1), 1);
        w.signRace(w.d(3), w.t(1), 1);
        w.signRace(w.d(4), w.t(2), 1);
        w.signRace(w.d(5), w.t(2), 1);
        w.toStep(11);
        return w;
    }

    @Nested class Offseason {
        private static final int NEXT = TestWorld.YEAR + 1;

        @Test void theyFollowTheirDriver(){
            TestWorld w = afterDriverZeroGoesTo(1, eager(1, 0, 0), 1);   // every contract is up
            engine(3).arrange(w.world);
            Engineers e = w.world.engineers();
            assertEquals(w.t(1), e.contractOf(0, NEXT).get().teamId());
            assertEquals(w.d(0), e.seatOf(0, NEXT).get().driverId());
            assertEquals(2, e.seasonsTogether(0, w.d(0), NEXT));
            assertEquals(w.t(0), e.contractOf(2, NEXT).get().teamId());   // driver 2's, the other way
            for(Team t : w.teams)
                assertEquals(2, e.of(t.getId(), NEXT).size());
        }
        @Test void theyMayQuitWhenTheirDriverLeaves(){
            TestWorld w = afterDriverZeroGoesTo(-1, eager(0, 1, 0), 3);
            engine(3).arrange(w.world);
            EngineerContract c = w.world.engineers().contractsOf(0).get(0);
            assertEquals(EngineerContract.End.DRIVER_LEFT, c.ended());
            assertEquals(TestWorld.YEAR, c.endSeason());
            assertNull(w.world.engineers().contractsOf(1).get(0).ended());   // the rest stay with theirs
            assertEquals(w.d(1), w.world.engineers().seatOf(1, NEXT).get().driverId());
        }
        @Test void retiredDriversTakeUpTheJob(){
            TestWorld w = afterDriverZeroGoesTo(-1, eager(0, 0, 1), 1);
            engine(3).arrange(w.world);
            Engineer former = w.world.engineers().formerDriver(w.d(0)).get();
            assertEquals(w.drivers.get(0).getName(), former.getName());
            assertEquals(NEXT, former.getFirstSeason());
            assertThrows(IllegalStateException.class, () -> w.world.engineers().addFormerDriver(w.d(0), 1, 1));
        }
        @Test void aTeamThatFoldsLetsThemGo() throws Exception {
            TestWorld w = new TestWorld();
            w.signFullGrid();
            engine(1).arrange(w.world);
            w.start(1);
            new SeasonRunner(new RandomDiceRoller(new Random(1))).finishSeason(w.world);
            OffseasonRunner runner = new OffseasonRunner(new RandomDiceRoller(new Random(5)), TestWorld.NAMES);
            for(int year = 0; year < 25; year++){
                for(OffseasonRunner.Pause p = runner.advance(w.world); p != OffseasonRunner.Pause.SEASON_STARTED; )
                    p = switch(p){
                        case ADDITIONS -> runner.finishAdditions(w.world);
                        case NEW_TEAMS -> {
                            for(PlannedTeam t : List.copyOf(w.world.pendingNewTeams()))
                                runner.nameTeam(w.world, t, io.rollingstart.engine.TeamGenerator.TeamDetails.withNewOrganization("New " + w.world.teams().size(), Nationality.USA, "New org " + w.world.teams().size()));
                            yield runner.advance(w.world);
                        }
                        default -> runner.confirmCalendars(w.world, OffseasonRunner.suggestedCalendars(w.world));
                    };
                int now = w.world.currentSeason().get().getYear();
                for(Team t : w.world.teams())
                    assertEquals(t.getStatus() == TeamStatus.ACTIVE ? 2 : 0, w.world.engineers().of(t.getId(), now).size());
                new SeasonRunner(new RandomDiceRoller(new Random(year))).finishSeason(w.world);
            }
            Engineers e = w.world.engineers();
            assertTrue(e.all().stream().anyMatch(x -> !x.isActive()));
            assertTrue(e.all().stream().filter(Engineer::isActive).allMatch(x -> x.ageIn(TestWorld.YEAR + 25) <= 70));
            Path file = dir.resolve("engineers.rollingstart");
            new JsonWorldStore().save(w.world, file);
            assertEquals(new Gson().toJson(w.world.toSave()), new Gson().toJson(new JsonWorldStore().load(file).toSave()));
        }
        @TempDir Path dir;
    }
}
