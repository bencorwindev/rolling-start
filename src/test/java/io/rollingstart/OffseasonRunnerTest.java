package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.OffseasonRunner.Pause;
import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.TeamGenerator.TeamDetails;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class OffseasonRunnerTest {
    @TempDir Path dir;

    private static OffseasonRunner runner(long seed){
        return new OffseasonRunner(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES);
    }

    // Basic world with a junior series, one season played and closed
    private static TestWorld closed(long seed){
        TestWorld w = new TestWorld();
        w.addJunior();
        w.signFullGrid();
        w.signJuniorGrid();
        w.defaultRaces = 2;
        w.start(2);
        new SeasonRunner(new RandomDiceRoller(new Random(seed))).finishSeason(w.world);
        return w;
    }

    // Names every planned team into a new organization
    private static void nameAll(OffseasonRunner runner, World world){
        for(PlannedTeam planned : world.pendingNewTeams())
            runner.nameTeam(world, planned, TeamDetails.withNewOrganization("New " + world.teams().size(), Nationality.GBR, "Owner " + world.organizations().size()));
    }

    // The user's part of an offseason: no additions, name any new teams, keep last season's calendars
    private static Pause playOffseason(OffseasonRunner runner, World world){
        assertEquals(Pause.ADDITIONS, runner.advance(world));
        Pause pause = runner.finishAdditions(world);
        if(pause == Pause.NEW_TEAMS){
            nameAll(runner, world);
            pause = runner.advance(world);
        }
        assertEquals(Pause.CALENDARS, pause);
        return runner.confirmCalendars(world, OffseasonRunner.suggestedCalendars(world));
    }

    private static void allSeatsFilledOnce(World world, int year){
        Set<Long> racing = new HashSet<>();
        for(Team team : world.teams())
            if(team.getStatus() == TeamStatus.ACTIVE){
                List<Long> drivers = world.raceDriversOf(team.getId(), year, 1);
                assertEquals(world.series(team.getSeriesId()).getCarsPerTeam(), drivers.size(), "team " + team.getId());
                for(long driverId : drivers)
                    assertTrue(racing.add(driverId), "driver " + driverId + " has two seats");
            }
    }

    @Nested class Pauses {
        @Test void stopsForAdditionsAfterCuts(){
            TestWorld w = closed(1);
            OffseasonRunner runner = runner(1);
            assertEquals(Pause.ADDITIONS, runner.advance(w.world));
            assertEquals(4, w.world.offseasonStep());
            assertFalse(w.world.newTeamsPlanned());
            assertEquals(Pause.ADDITIONS, runner.advance(w.world));   // asking again changes nothing
            assertEquals(4, w.world.offseasonStep());
        }
        @Test void stopsForEachNewTeamToBeNamed(){
            TestWorld w = closed(2);
            OffseasonRunner runner = runner(2);
            runner.advance(w.world);
            w.underThreshold(w.o(2));
            w.world.foldTeam(w.t(5));   // Org 2's junior team; the series falls below its minimum
            assertEquals(Pause.NEW_TEAMS, runner.finishAdditions(w.world));
            assertTrue(w.world.pendingNewTeams().contains(new PlannedTeam(w.teams.get(5).getSeriesId(), PlannedTeam.Kind.REQUIRED)));
            assertEquals(Pause.NEW_TEAMS, runner.advance(w.world));   // still waiting for names
            nameAll(runner, w.world);
            assertEquals(Pause.CALENDARS, runner.advance(w.world));
            assertEquals(5, w.world.offseasonStep());
        }
        @Test void calendarsStartTheSeason(){
            TestWorld w = closed(3);
            OffseasonRunner runner = runner(3);
            assertEquals(Pause.SEASON_STARTED, playOffseason(runner, w.world));
            assertEquals(World.Phase.IN_SEASON, w.world.phase());
            assertEquals(YEAR + 1, w.world.currentSeason().get().getYear());
            allSeatsFilledOnce(w.world, YEAR + 1);
        }
        @Test void suggestedCalendarsRepeatLastSeason(){
            TestWorld w = closed(4);
            Map<Long, List<Long>> suggested = OffseasonRunner.suggestedCalendars(w.world);
            assertEquals(w.world.currentSeason().get().getCalendars(), suggested);
        }
        @Test void onlyAtTheirSteps(){
            TestWorld w = closed(5);
            OffseasonRunner runner = runner(5);
            assertThrows(IllegalStateException.class, () -> runner.confirmCalendars(w.world, OffseasonRunner.suggestedCalendars(w.world)));
            runner.advance(w.world);
            runner.finishAdditions(w.world);
            nameAll(runner, w.world);
            runner.advance(w.world);
            assertThrows(IllegalStateException.class, () -> runner.finishAdditions(w.world));
            runner.confirmCalendars(w.world, OffseasonRunner.suggestedCalendars(w.world));
            assertThrows(IllegalStateException.class, () -> runner.advance(w.world));   // in season now
        }
    }

    @Nested class UserAdditions {
        // A series added at the pause gets required teams up to its minimum, and needs its own calendar
        @Test void newSeriesGetsTeamsAndNeedsACalendar(){
            TestWorld w = closed(6);
            OffseasonRunner runner = runner(6);
            runner.advance(w.world);
            Pyramid sprint = w.world.addPyramid("Sprint", 0.5);
            Series cup = w.world.addSeries("Sprint Cup", sprint.getID(), 1, 1, 3, 4, w.simple.getId(), RaceLength.laps(10));
            assertEquals(Pause.NEW_TEAMS, runner.finishAdditions(w.world));
            assertEquals(3, w.world.pendingNewTeams().stream().filter(p -> p.seriesId() == cup.getId()).count());
            nameAll(runner, w.world);
            assertEquals(Pause.CALENDARS, runner.advance(w.world));
            Map<Long, List<Long>> suggested = OffseasonRunner.suggestedCalendars(w.world);
            assertFalse(suggested.containsKey(cup.getId()));
            assertThrows(IllegalArgumentException.class, () -> runner.confirmCalendars(w.world, suggested));
            Map<Long, List<Long>> calendars = new LinkedHashMap<>(suggested);
            calendars.put(cup.getId(), List.of(w.oval.getId()));
            assertEquals(Pause.SEASON_STARTED, runner.confirmCalendars(w.world, calendars));
            assertEquals(3, w.world.activeTeamsIn(cup.getId()).size());
            allSeatsFilledOnce(w.world, YEAR + 1);
        }
    }

    // 1.3.1: calendars already set at the pause (such as written into a save) come back as the suggestions
    @Nested class SetCalendars {
        @Test void areSuggestedAgainAfterLoading() throws Exception {
            TestWorld w = closed(6);
            OffseasonRunner runner = runner(6);
            runner.advance(w.world);
            Series cup = w.world.addSeries("Sprint Cup", w.world.addPyramid("Sprint", 0.5).getID(), 1, 1, 3, 4, w.simple.getId(), RaceLength.laps(10));
            runner.finishAdditions(w.world);
            nameAll(runner, w.world);
            assertEquals(Pause.CALENDARS, runner.advance(w.world));
            Map<Long, List<Long>> calendars = new LinkedHashMap<>(OffseasonRunner.suggestedCalendars(w.world));
            calendars.put(cup.getId(), List.of(w.oval.getId(), w.road.getId()));
            w.world.setCalendars(calendars, Map.of(), Map.of(cup.getId(), List.of(3, 7)));
            w.world.setRaceNames(Map.of(cup.getId(), Map.of(7, "Sprint Classic")));
            Path file = dir.resolve("set.rollingstart");
            new JsonWorldStore().save(w.world, file);
            World loaded = new JsonWorldStore().load(file);
            assertEquals(5, loaded.offseasonStep());
            assertEquals(List.of(w.oval.getId(), w.road.getId()), OffseasonRunner.suggestedCalendars(loaded).get(cup.getId()));
            assertEquals(List.of(3, 7), OffseasonRunner.suggestedWeekends(loaded).get(cup.getId()));
            assertEquals("Sprint Classic", OffseasonRunner.suggestedRaceNames(loaded).get(cup.getId()).get(7));
            assertEquals(Pause.SEASON_STARTED, runner(6).confirmCalendars(loaded, OffseasonRunner.suggestedCalendars(loaded), OffseasonRunner.suggestedRaceLengths(loaded),
                OffseasonRunner.suggestedWeekends(loaded), OffseasonRunner.suggestedGuestRaces(loaded), OffseasonRunner.suggestedRaceNames(loaded)));
        }
    }

    @Nested class Saving {
        // A career saved while new teams wait for names resumes there, with the same plan
        @Test void resumesAtThePause() throws Exception {
            TestWorld w = closed(7);
            OffseasonRunner runner = runner(7);
            runner.advance(w.world);
            w.underThreshold(w.o(2));
            w.world.foldTeam(w.t(5));
            runner.finishAdditions(w.world);
            List<PlannedTeam> plan = w.world.pendingNewTeams();
            WorldStore store = new JsonWorldStore();
            Path file = dir.resolve("career.json.gz");
            store.save(w.world, file);

            World loaded = store.load(file);
            assertEquals(4, loaded.offseasonStep());
            assertTrue(loaded.newTeamsPlanned());
            assertEquals(plan, loaded.pendingNewTeams());
            assertThrows(IllegalStateException.class, () -> loaded.planNewTeams(TestWorld.ALWAYS_EXPAND));
            OffseasonRunner resumed = runner(8);
            assertEquals(Pause.NEW_TEAMS, resumed.advance(loaded));
            nameAll(resumed, loaded);
            assertEquals(Pause.CALENDARS, resumed.advance(loaded));
            assertEquals(Pause.SEASON_STARTED, resumed.confirmCalendars(loaded, OffseasonRunner.suggestedCalendars(loaded)));
        }
    }

    @Nested class Graduation {
        // Kid (18) is in Org 0's academy and races for Org 0's tier-1 team on a two-year deal
        private static TestWorld academyGraduate(){
            TestWorld w = new TestWorld();
            Driver kid = w.world.addDriver("Kid", 2008, Nationality.GBR, Gender.MALE, 1.2, TestWorld.NEUTRAL, false);
            w.drivers.add(kid);
            w.world.addAcademyContract(kid.getId(), w.o(0));
            w.signRace(kid.getId(), w.t(0), 2);
            w.signRace(w.d(1), w.t(0), 1);
            for(int i = 2; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.start(1);
            new SeasonRunner(new RandomDiceRoller(new Random(9))).finishSeason(w.world);
            return w;
        }
        @Test void graduatesInStepTwelve(){
            TestWorld w = academyGraduate();
            AcademyContract place = w.world.academyOf(w.d(6), YEAR).get();
            playOffseason(runner(9), w.world);
            assertTrue(place.hasExited());
            assertEquals(AcademyExitReason.GRADUATED, place.getExitReason().get());
            assertEquals(YEAR, place.getExitSeason());
        }
        @Test void seasonWontStartBeforeGraduation(){
            TestWorld w = academyGraduate();
            w.toStep(12);
            Exception e = assertThrows(IllegalStateException.class, w.world::startSeason);
            assertEquals("Driver " + w.d(6) + " has a tier-1 seat with their academy's team and must graduate first", e.getMessage());
        }
    }

    // Every engine through the runner, season after season; every seat filled every year
    @Nested class WholeCareer {
        @Test void tenSeasons(){
            for(long seed = 0; seed < 3; seed++){
                TestWorld w = new TestWorld();
                w.addJunior();
                RandomDiceRoller dice = new RandomDiceRoller(new Random(seed));
                OffseasonRunner runner = new OffseasonRunner(dice, TestWorld.NAMES);
                w.signFullGrid();
                w.signJuniorGrid();
                w.start(4);
                List<Integer> teamCounts = new ArrayList<>();
                for(int year = 0; year < 10; year++){
                    new SeasonRunner(dice).finishSeason(w.world);
                    assertEquals(Pause.SEASON_STARTED, playOffseason(runner, w.world));
                    allSeatsFilledOnce(w.world, YEAR + year + 1);
                    teamCounts.add((int) w.world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE).count());
                }
                assertEquals(YEAR + 10, w.world.currentSeason().get().getYear());
                for(Series series : w.world.allSeries()){
                    int active = w.world.activeTeamsIn(series.getId()).size();
                    assertTrue(active >= series.getMinTeams() && active <= series.getMaxTeams(), series.getName() + " has " + active);
                }
            }
        }
    }
}
