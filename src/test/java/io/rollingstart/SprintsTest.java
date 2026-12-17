package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.RaceSimulator;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.1: sprints, extra races just before a race at its track that week, with their own points and
// length and a grid that can reverse its top qualifiers; and races scored by their own system
public class SprintsTest {
    private static final List<Integer> SPRINT_POINTS = List.of(8, 7, 6, 5, 4, 3, 2, 1);
    private static final List<Integer> LONG_RACE = List.of(50, 36, 30, 24, 20, 16);

    // Three rounds: a sprint (top 4 reversed) and a race in week 1, then a race in week 2 scored by its own system
    private static TestWorld world(int reversed){
        TestWorld w = new TestWorld();
        ScoringSystem sprint = w.world.addScoringSystem("Sprint", SPRINT_POINTS, 0, 0, 0);
        ScoringSystem endurance = w.world.addScoringSystem("Long race", LONG_RACE, 1, 0, 0);
        w.signFullGrid();
        long road = w.road.getId(), formula = w.formula.getId();
        w.world.setCalendars(Map.of(formula, List.of(road, road, road)), Map.of(formula, Map.of(1, RaceLength.laps(10))), Map.of(formula, List.of(1, 1, 2)), Map.of(),
            Map.of(formula, Map.of(1, RaceFormat.sprint(reversed, OptionalLong.of(sprint.getId())), 3, RaceFormat.scoredBy(endurance.getId()))));
        w.numberCars();
        w.world.startSeason();
        return w;
    }
    private static RaceResult next(TestWorld w, int seed){
        w.defaultLineups();
        return new RaceSimulator(new RandomDiceRoller(new Random(seed))).runRace(w.world, w.formula.getId());
    }
    private static ScoringSystem named(World world, String name){
        return world.scoringSystems().stream().filter(s -> s.getName().equals(name)).findFirst().orElseThrow();
    }

    @Test void theSprintRunsFirstWithItsOwnPointsLengthAndReversedGrid(){
        TestWorld w = world(4);
        Season season = w.world.currentSeason().get();
        assertEquals(List.of(1, 2, 3), season.weekendsFor(w.formula.getId()));
        assertTrue(season.isSprint(w.formula.getId(), 1));
        assertEquals(2, season.mainRaceCount(w.formula.getId()));
        assertEquals("Road Course Sprint", w.world.raceTitle(w.formula.getId(), TestWorld.YEAR, 1).replace(w.road.getName(), "Road Course"));

        RaceResult sprint = next(w, 3);
        assertTrue(sprint.isSprint());
        assertEquals(4, sprint.getReversedGrid());
        assertEquals(10, sprint.getTotalLaps());
        assertEquals(named(w.world, "Sprint").getId(), sprint.getScoringSystemId());
        List<RaceEntry> byQualifying = sprint.carLeads().stream().filter(e -> e.gridPosition().isPresent())
            .sorted(Comparator.comparingDouble(RaceEntry::qualifyingScore).reversed()).toList();
        assertEquals(List.of(4, 3, 2, 1, 5, 6), byQualifying.stream().map(e -> e.gridPosition().getAsInt()).toList());
        RaceEntry winner = sprint.winner().get();
        assertEquals(8, winner.points());
        assertTrue(sprint.raceWinner().isEmpty());

        RaceResult race = next(w, 4);
        assertFalse(race.isSprint());
        assertEquals(w.formula.getScoringSystemId(), race.getScoringSystemId());
        assertEquals(60, race.getTotalLaps());
        List<RaceEntry> raceGrid = race.carLeads().stream().sorted(Comparator.comparingInt(e -> e.gridPosition().getAsInt())).toList();
        for(int i = 1; i < raceGrid.size(); i++)
            assertTrue(raceGrid.get(i).qualifyingScore() <= raceGrid.get(i - 1).qualifyingScore(), "the race's grid is its own qualifying order");

        RaceResult long_ = next(w, 5);
        assertEquals(named(w.world, "Long race").getId(), long_.getScoringSystemId());
        RaceEntry first = long_.winner().get();
        assertEquals(50 + (first.pole() ? 1 : 0), first.points());
    }

    @Test void sprintWinsCountApart(){
        TestWorld w = world(0);
        RaceResult sprint = next(w, 6);
        long sprintWinner = sprint.winner().get().driverId();
        CareerStats stats = w.world.careerStats(sprintWinner);
        assertEquals(0, stats.wins());
        assertEquals(0, stats.starts());
        assertEquals(1, stats.sprintWins());
        assertEquals(1, stats.sprintPodiums());
        assertEquals(sprint.winner().get().points(), stats.points());
        int sprintPoles = (int) sprint.getEntries().stream().filter(RaceEntry::pole).count();
        assertEquals(1, sprintPoles);
        RaceEntry pole = sprint.poleSitter().get();
        assertEquals(1, w.world.careerStats(pole.driverId()).sprintPoles());
        assertEquals(0, w.world.careerStats(pole.driverId()).poles());
        next(w, 7);
        assertEquals(1, w.world.careerStats(sprintWinner).sprintWins());
        int races = w.world.drivers().stream().mapToInt(d -> w.world.careerStats(d.getId()).wins()).sum();
        assertEquals(1, races, "only the race has a winner");
    }

    @Test void sprintsCarryTheirWeekAndAreChecked(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        long road = w.road.getId(), oval = w.oval.getId(), formula = w.formula.getId();
        Map<Long, List<Long>> calendar = Map.of(formula, List.of(road, oval, road));
        Map<Long, List<Integer>> weeks = Map.of(formula, List.of(1, 1, 2));
        // a sprint at another track from its race, after its race, or as the last race
        assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(calendar, Map.of(), weeks, Map.of(), Map.of(formula, Map.of(1, RaceFormat.sprint(0, OptionalLong.empty())))));
        assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(formula, List.of(road, road)), Map.of(), Map.of(formula, List.of(1, 2)), Map.of(),
            Map.of(formula, Map.of(1, RaceFormat.sprint(0, OptionalLong.empty())))));
        assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(calendar, Map.of(), weeks, Map.of(), Map.of(formula, Map.of(3, RaceFormat.sprint(0, OptionalLong.empty())))));
        assertThrows(IllegalArgumentException.class, () -> new RaceFormat(false, 3, OptionalLong.empty()));
        assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(calendar, Map.of(), weeks, Map.of(), Map.of(formula, Map.of(3, RaceFormat.scoredBy(99)))));

        // four races and four sprints in one week, but not five races
        List<Long> eight = new ArrayList<>(), five = new ArrayList<>();
        for(int i = 0; i < 8; i++) eight.add(road);
        for(int i = 0; i < 5; i++) five.add(road);
        Map<Integer, RaceFormat> sprints = Map.of(1, RaceFormat.sprint(0, OptionalLong.empty()), 3, RaceFormat.sprint(0, OptionalLong.empty()),
            5, RaceFormat.sprint(0, OptionalLong.empty()), 7, RaceFormat.sprint(0, OptionalLong.empty()));
        w.world.setCalendars(Map.of(formula, eight), Map.of(), Map.of(formula, List.of(1, 1, 1, 1, 1, 1, 1, 1)), Map.of(), Map.of(formula, sprints));
        assertEquals(sprints, w.world.upcomingFormats().get(formula));
        Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(formula, five), Map.of(), Map.of(formula, List.of(1, 1, 1, 1, 1)), Map.of(), Map.of()));
        assertTrue(e.getMessage().contains("more than 4 races"), e.getMessage());
        w.world.setCalendars(Map.of(formula, five), Map.of(), Map.of(formula, List.of(1, 1, 1, 1, 1)), Map.of(), Map.of(formula, Map.of(1, RaceFormat.sprint(0, OptionalLong.empty()))));
    }

    @Test void playoffSprintsBelongToTheRegularSeason(){
        TestWorld w = new TestWorld();
        w.world.changePlayoffs(w.formula.getId(), new PlayoffFormat(4, List.of(new PlayoffFormat.Round(1, 2)), 1, PlayoffFormat.FinalRule.BEST_FINISHER, 5, 1, List.of()));
        long road = w.road.getId(), formula = w.formula.getId();
        Map<Long, List<Long>> calendar = Map.of(formula, List.of(road, road, road, road));
        Map<Long, List<Integer>> weeks = Map.of(formula, List.of(1, 1, 2, 2));
        Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(calendar, Map.of(), weeks, Map.of(), Map.of(formula, Map.of(3, RaceFormat.sprint(0, OptionalLong.empty())))));
        assertTrue(e.getMessage().contains("regular season"), e.getMessage());
        w.world.setCalendars(calendar, Map.of(), weeks, Map.of(), Map.of(formula, Map.of(1, RaceFormat.sprint(0, OptionalLong.empty()))));
    }

    @TempDir Path dir;

    @Test void sprintsSurviveASave() throws java.io.IOException {
        TestWorld w = world(4);
        RaceResult sprint = next(w, 8);
        Path file = dir.resolve("sprints.rollingstart");
        new JsonWorldStore().save(w.world, file);
        World loaded = new JsonWorldStore().load(file);
        RaceResult back = loaded.raceResult(sprint.getId());
        assertTrue(back.isSprint());
        assertEquals(4, back.getReversedGrid());
        assertEquals(sprint.getEntries(), back.getEntries());
        assertEquals(w.world.currentSeason().get().getFormats(), loaded.currentSeason().get().getFormats());
        assertEquals(1, loaded.careerStats(sprint.winner().get().driverId()).sprintWins());
    }

    @Test void upcomingSprintsSurviveASaveAndAClassRacesThem(){
        TestWorld w = new TestWorld();
        Series gt = w.world.addClass(w.formula.getId(), "Prototype", "GT", 1, 3, 6, 0.1);
        ScoringSystem sprintPoints = w.world.addScoringSystem("Sprint", SPRINT_POINTS, 0, 0, 0);
        long road = w.road.getId(), formula = w.formula.getId();
        Map<Integer, RaceFormat> formats = Map.of(1, RaceFormat.sprint(2, OptionalLong.of(sprintPoints.getId())));
        w.world.setCalendars(Map.of(formula, List.of(road, road)), Map.of(), Map.of(formula, List.of(1, 1)), Map.of(), Map.of(formula, formats));
        assertEquals(formats, w.world.upcomingFormats().get(gt.getId()));
        assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(formula, List.of(road, road)), Map.of(), Map.of(formula, List.of(1, 1)), Map.of(),
            Map.of(gt.getId(), formats)));
        World copy = World.restore(w.world.toSave());
        assertEquals(w.world.upcomingFormats(), copy.upcomingFormats());
        assertEquals(Set.of(formula, gt.getId()), copy.upcomingFormats().keySet());
    }

    // Next season's suggested calendars keep each sprint with its race; confirming them puts it back before it
    @Test void sprintsCarryIntoNextSeason(){
        TestWorld w = world(4);
        for(int seed = 1; seed <= 3; seed++)
            next(w, seed);
        w.world.closeSeason(new FixedDiceRoller());
        w.toStep(5);
        java.util.List<io.rollingstart.engine.SeasonCalendars.Race> races = io.rollingstart.engine.SeasonCalendars.of(w.world).races(w.formula.getId());
        assertEquals(2, races.size());
        assertEquals(new io.rollingstart.engine.SeasonCalendars.Sprint(RaceLength.laps(10), 4, OptionalLong.of(named(w.world, "Sprint").getId())), races.get(0).sprint());
        assertEquals(OptionalLong.of(named(w.world, "Long race").getId()), races.get(1).scoring());
        assertEquals(null, races.get(1).sprint());
        Map<Integer, RaceFormat> before = w.world.currentSeason().get().getFormats().get(w.formula.getId());
        new io.rollingstart.engine.OffseasonRunner(new RandomDiceRoller(new Random(5)), TestWorld.NAMES).confirmVoted(w.world);   // runs on to the new season
        Season next = w.world.currentSeason().get();
        assertEquals(TestWorld.YEAR + 1, next.getYear());
        assertEquals(before, next.getFormats().get(w.formula.getId()));
        assertEquals(Map.of(1, RaceLength.laps(10)), next.getRaceLengths().get(w.formula.getId()));
        assertEquals(List.of(1, 1, 2), next.weeksFor(w.formula.getId()));
    }
}
