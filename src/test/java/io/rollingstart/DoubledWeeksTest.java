package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.SeasonRunner;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.3: a series can race up to four times in a week. Formula races twice in week 1 and once in
// week 3; Junior once in weeks 1 and 2. Week 1 takes two race days (rounds 1 and 2), so week 2
// is round 3 and week 3 is round 4.
public class DoubledWeeksTest {
    private static TestWorld doubled(){
        TestWorld w = new TestWorld();
        Series junior = w.addJunior();
        w.signFullGrid();
        w.signJuniorGrid();
        long f = w.formula.getId(), j = junior.getId();
        w.world.setCalendars(Map.of(f, List.of(w.road.getId(), w.oval.getId(), w.road.getId()), j, List.of(w.road.getId(), w.road.getId())),
            Map.of(f, Map.of(2, new RaceLength(RaceLength.Kind.LAPS, 40))), Map.of(f, List.of(1, 1, 3), j, List.of(1, 2)), Map.of(f, Set.of(4)));
        w.world.setRaceNames(Map.of(f, Map.of(2, "Night Race")));
        w.numberCars();
        w.world.startSeason();
        return w;
    }
    private static long junior(TestWorld w){
        return w.world.team(w.t(3)).getSeriesId();
    }

    @Nested class Rounds {
        @Test void weeksBecomeRaceDays(){
            assertEquals(Map.of(0L, List.of(1, 2, 4), 1L, List.of(1, 3)), Season.roundsFor(Map.of(0L, List.of(1, 1, 3), 1L, List.of(1, 2))));
            assertEquals(Map.of(0L, List.of(1, 3, 5)), Season.roundsFor(Map.of(0L, List.of(1, 3, 5))));   // no doubled week: rounds are weeks
            assertEquals(Map.of(0L, List.of(2, 3, 4, 5, 6)), Season.roundsFor(Map.of(0L, List.of(2, 2, 2, 2, 3))));
        }
        @Test void theSeasonKnowsEachRacesWeek(){
            TestWorld w = doubled();
            Season season = w.world.currentSeason().get();
            assertEquals(List.of(1, 2, 4), season.weekendsFor(w.formula.getId()));
            assertEquals(List.of(1, 1, 3), season.weeksFor(w.formula.getId()));
            assertEquals(List.of(1, 3), season.weekendsFor(junior(w)));
            assertEquals(4, season.roundCount());
            assertEquals(1, season.weekOf(2));
            assertEquals(2, season.weekOf(3));
            assertEquals(3, season.weekOf(4));
            assertTrue(season.hasDoubledWeeks());
        }
        @Test void lengthsGuestsAndNamesFollowTheirRace(){
            TestWorld w = doubled();
            Season season = w.world.currentSeason().get();
            assertEquals(40, season.raceLengthFor(w.formula.getId(), 2).get().value());
            assertTrue(season.openToGuests(w.formula.getId(), 4));
            assertEquals("Night Race", w.world.raceTitle(w.formula.getId(), YEAR, 2));
            assertEquals("Lakeside", w.world.raceTitle(w.formula.getId(), YEAR, 1));
        }
    }

    @Nested class Racing {
        @Test void everyRaceRunsInOrder(){
            TestWorld w = doubled();
            new SeasonRunner(new RandomDiceRoller(new Random(3))).finishSeason(w.world);
            assertEquals(3, w.world.resultsFor(YEAR, w.formula.getId()).size());
            assertEquals(2, w.world.resultsFor(YEAR, junior(w)).size());
            assertEquals(List.of(1, 2, 4), w.world.resultsFor(YEAR, w.formula.getId()).stream().map(RaceResult::getRound).toList());
            assertEquals(40, w.world.resultsFor(YEAR, w.formula.getId()).get(1).getTotalLaps());
        }
        @Test void nextSeasonSuggestsTheSameWeeks(){
            TestWorld w = doubled();
            new SeasonRunner(new RandomDiceRoller(new Random(3))).finishSeason(w.world);
            w.toStep(5);
            Map<Long, List<Integer>> weeks = OffseasonRunner.suggestedWeekends(w.world);
            assertEquals(List.of(1, 1, 3), weeks.get(w.formula.getId()));
            Map<Long, Map<Integer, String>> names = OffseasonRunner.suggestedRaceNames(w.world);   // fetched with the rest, as the calendars page does
            w.world.setCalendars(OffseasonRunner.suggestedCalendars(w.world), OffseasonRunner.suggestedRaceLengths(w.world), weeks, OffseasonRunner.suggestedGuestRaces(w.world));
            w.world.setRaceNames(names);
            assertEquals(List.of(1, 2, 4), w.world.upcomingWeekends().get(w.formula.getId()));
            assertEquals(Map.of(w.formula.getId(), Map.of(2, "Night Race")), w.world.upcomingRaceNames());
        }
    }

    @Nested class Saves {
        @Test void weeksAreKept(){
            TestWorld w = doubled();
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(List.of(1, 1, 3), loaded.currentSeason().get().weeksFor(w.formula.getId()));
            assertEquals(List.of(1, 2, 4), loaded.currentSeason().get().weekendsFor(w.formula.getId()));
        }
        @Test void seasonsWithoutDoubledWeeksStoreNoWeeks(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(2);
            assertFalse(w.world.currentSeason().get().hasDoubledWeeks());
            assertTrue(new Gson().toJson(w.world.toSave()).contains("\"weekends\":[1,2]"));
            assertFalse(new Gson().toJson(w.world.toSave()).contains("\"weeks\""));
        }
    }
}
