package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.RaceSimulator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.1: classes. Formula (now the "Proto" class) gains a "GT" class: three one-car teams
// (teams 3-5, drivers 6-8) racing in Formula's races with laps 10% slower.
public class ClassesTest {
    private static Series addGt(TestWorld w){
        Series gt = w.world.addClass(w.formula.getId(), "Proto", "GT", 1, 3, 4, 0.10);
        for(int i = 0; i < 3; i++){
            Organization owner = w.world.addOrganization("GT Org " + i, ManagementStyle.NEUTRAL, 10_000_000);
            w.teams.add(w.world.addStartingTeam("GT " + i, gt.getId(), owner.getId(), Nationality.USA, 1.2, TestWorld.NEUTRAL));
            w.drivers.add(w.world.addDriver("GT driver " + i, 2000, Nationality.USA, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
        }
        return gt;
    }
    private static TestWorld racing(){
        TestWorld w = new TestWorld();
        Series gt = addGt(w);
        w.signFullGrid();
        for(int i = 0; i < 3; i++)
            w.signRace(w.d(6 + i), w.t(3 + i), 1);
        w.startWith(Map.of(w.formula.getId(), List.of(w.road.getId(), w.road.getId())));   // GT follows
        assertTrue(gt.isClass());
        return w;
    }
    private static Series gt(TestWorld w){
        return w.world.series(w.world.team(w.t(3)).getSeriesId());
    }

    @Nested class Setup {
        @Test void aClassSharesItsHostsRacesButHasItsOwnTeams(){
            TestWorld w = new TestWorld();
            Series gt = addGt(w);
            assertEquals("Formula GT", gt.getName());
            assertEquals(Optional.of("GT"), gt.getClassName());
            assertEquals(Optional.of("Proto"), w.formula.getClassName());
            assertEquals(w.formula.getTier(), gt.getTier());
            assertEquals(w.formula.getPyramidId(), gt.getPyramidId());
            assertEquals(List.of(w.formula, gt), w.world.classGroup(gt.getId()));
            assertEquals(w.formula, w.world.hostOf(gt.getId()));
            assertEquals(0.10, gt.getPaceOffset());
            assertEquals(1, gt.getCarsPerTeam());
        }
        @Test void classesFollowTheirHost(){
            TestWorld w = new TestWorld();
            Series gt = addGt(w);
            w.world.changeStages(w.formula.getId(), 3);
            assertEquals(3, gt.getStages());
            w.world.changeScoringSystem(w.formula.getId(), w.bonus.getId());
            assertEquals(w.bonus.getId(), gt.getScoringSystemId());
            w.world.changeRaceLength(w.formula.getId(), RaceLength.hours(6));
            assertEquals(RaceLength.hours(6), gt.getRaceLength());
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.changeStages(gt.getId(), 2));
            assertEquals("Formula GT is a class of Formula and follows it for its stages", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.changePlayoffs(w.formula.getId(), PlayoffFormat.preset()));
        }
        @Test void noClassesWithPlayoffsAndNoDuplicateNames(){
            TestWorld w = new TestWorld();
            addGt(w);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addClass(w.formula.getId(), null, "gt", 1, 3, 4, 0.2));
            assertEquals("Formula already has a gt class", e.getMessage());
            TestWorld p = new TestWorld();
            p.world.changePlayoffs(p.formula.getId(), PlayoffFormat.preset());
            assertThrows(IllegalArgumentException.class, () -> p.world.addClass(p.formula.getId(), "A", "B", 1, 3, 4, 0.1));
        }
        @Test void aHostWithClassesIsRemovedOnlyAfterThem(){
            World world = new World(Rules.defaults(), YEAR);
            world.addPyramid("World", 1.0);
            world.addScoringSystem("Simple", List.of(10, 6, 4), 0, 0, 0);
            Series host = world.addSeries("Endurance", 0, 1, 2, 3, 5, 0, TestWorld.TEST_LENGTH);
            Series gt = world.addClass(host.getId(), "Proto", "GT", 1, 3, 4, 0.1);
            assertThrows(IllegalStateException.class, () -> world.removeSeries(host.getId()));
            world.removeSeries(gt.getId());
            assertEquals(Optional.empty(), world.series(host.getId()).getClassName());
        }
    }

    @Nested class Racing {
        @Test void calendarsFollowTheHost(){
            TestWorld w = racing();
            Season season = w.world.currentSeason().get();
            assertEquals(season.calendarFor(w.formula.getId()), season.calendarFor(gt(w).getId()));
        }
        @Test void aDifferentClassCalendarIsRefused(){
            TestWorld w = new TestWorld();
            Series gt = addGt(w);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId()), gt.getId(), List.of(w.oval.getId()))));
            assertEquals("Formula GT is a class; it races in Formula's races", e.getMessage());
        }
        // 60 laps of 85.7 s for the leaders; GT laps take 10% longer, so 54 fit in the same time
        @Test void theSlowerClassCompletesFewerLaps(){
            TestWorld w = racing();
            assertEquals(60, w.world.totalLapsFor(w.formula.getId(), YEAR, 1));
            assertEquals(54, w.world.totalLapsFor(gt(w).getId(), YEAR, 1));
            w.defaultLineups();
            List<RaceResult> results = new RaceSimulator(new RandomDiceRoller(new Random(5))).runRound(w.world);
            RaceResult proto = results.stream().filter(r -> r.getSeriesId() == w.formula.getId()).findFirst().get();
            RaceResult gtResult = results.stream().filter(r -> r.getSeriesId() == gt(w).getId()).findFirst().get();
            assertEquals(54, gtResult.getTotalLaps());
            long protoTime = proto.winner().get().raceTimeMillis().orElse(0);
            long gtTime = gtResult.winner().get().raceTimeMillis().orElse(0);
            if(protoTime > 0 && gtTime > 0)
                assertTrue(Math.abs(gtTime - protoTime) < protoTime * 0.06, protoTime + " vs " + gtTime);   // both run about the same time
        }
        @Test void eachClassHasItsOwnChampionship(){
            TestWorld w = racing();
            w.runRound();
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            Season season = w.world.season(YEAR);
            long gtChampion = season.finalStandings(gt(w).getId()).get().driverChampion();
            assertTrue(List.of(w.d(6), w.d(7), w.d(8)).contains(gtChampion));
            assertEquals(1, w.world.careerStats(gtChampion).championships());
            assertEquals(3, season.finalStandings(gt(w).getId()).get().drivers().size());
        }
        @Test void carNumbersAreUniqueAcrossClasses(){
            TestWorld w = new TestWorld();
            Series gt = addGt(w);
            w.signFullGrid();
            for(int i = 0; i < 3; i++)
                w.signRace(w.d(6 + i), w.t(3 + i), 1);
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId())));
            w.world.assignCarNumber(w.d(0), 7);
            assertFalse(w.world.allowedCarNumbers(w.d(6)).contains(7));
            assertTrue(gt.isClass());
        }
    }

    // Classes count as one series for reserves: another class's driver only from the same organization
    @Nested class Reserves {
        @Test void anotherClassCountsAsTheSameSeries(){
            TestWorld w = new TestWorld();
            addGt(w);
            w.signRace(w.d(6), w.t(3), 1);   // a GT driver (GT Org 0)
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signReserve(w.d(6), w.t(0)));
            assertTrue(e.getMessage().contains("same series, different organization"), e.getMessage());
        }
    }

    @Nested class History {
        @Test void classesSurviveASave(){
            TestWorld w = racing();
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            Series gt = loaded.series(gt(w).getId());
            assertTrue(gt.isClass());
            assertEquals(Optional.of("GT"), gt.getClassName());
            assertEquals(Optional.of("Proto"), loaded.series(w.formula.getId()).getClassName());
            assertEquals(0.10, gt.getPaceOffset());
        }
        // Mid-save: a class added in step 4 gets required teams, and the calendar follows
        @Test void aClassAddedBetweenSeasonsGetsTeams(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(4);
            Series gt = w.world.addClass(w.formula.getId(), "Proto", "GT", 1, 3, 4, 0.1);
            List<PlannedTeam> plan = w.world.planNewTeams(TestWorld.NO_EXPANSION);
            assertEquals(3, plan.stream().filter(p -> p.seriesId() == gt.getId()).count());
            for(int i = 0; i < 3; i++)
                w.world.addRequiredTeam("GT " + i, gt.getId(), w.world.addOrganization("GT Org " + i, ManagementStyle.NEUTRAL, 5_000_000).getId(), Nationality.USA, 1.1, TestWorld.NEUTRAL);
            w.toStep(5);
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId(), w.oval.getId())));
            assertEquals(List.of(w.road.getId(), w.oval.getId()), w.world.upcomingCalendars().get().get(gt.getId()));
        }
    }
}
