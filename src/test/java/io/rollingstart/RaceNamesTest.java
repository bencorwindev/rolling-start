package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.rollingstart.engine.OffseasonRunner;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// Races can have their own names, set with the calendars; the rest are called after their track
public class RaceNamesTest {
    // Formula with three races at Lakeside, the second called the Lakeside 500
    private static TestWorld named(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.world.setCalendars(w.calendars(3));
        w.world.setRaceNames(Map.of(w.formula.getId(), Map.of(2, "Lakeside 500", 3, "   ")));
        w.numberCars();
        w.world.startSeason();
        return w;
    }

    @Nested class Naming {
        @Test void namedOrCalledAfterTheTrack(){
            TestWorld w = named();
            long f = w.formula.getId();
            assertEquals(Optional.empty(), w.world.raceName(f, YEAR, 1));
            assertEquals("Lakeside 500", w.world.raceName(f, YEAR, 2).get());
            assertEquals(Optional.empty(), w.world.raceName(f, YEAR, 3));   // blank: the track's name
            assertEquals("Lakeside", w.world.raceTitle(f, YEAR, 1));
            assertEquals("Lakeside 500", w.world.raceTitle(f, YEAR, 2));
            assertEquals(Map.of(f, Map.of(2, "Lakeside 500")), w.world.raceNamesOf(YEAR));
        }
        @Test void resultsUseTheName(){
            TestWorld w = named();
            w.runRound();
            w.runRound();
            RaceResult second = w.world.resultsFor(YEAR, w.formula.getId()).get(1);
            assertEquals("Lakeside 500", w.world.raceTitle(second));
            assertEquals("Lakeside", w.world.raceTitle(w.world.resultsFor(YEAR, w.formula.getId()).get(0)));
        }
        @Test void classesTakeTheirSeriesNames(){
            TestWorld w = new TestWorld();
            Series gt = w.world.addClass(w.formula.getId(), "Proto", "GT", 1, 3, 4, 0.10);
            w.world.setCalendars(w.calendars(2));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setRaceNames(Map.of(gt.getId(), Map.of(1, "GT Cup"))));
            assertEquals("Formula GT is a class; name its series' races instead", e.getMessage());
            w.world.setRaceNames(Map.of(w.formula.getId(), Map.of(1, "Opener")));
            assertTrue(w.world.upcomingRaceNames().containsKey(w.formula.getId()));
        }
    }

    @Nested class Rules {
        @Test void onlyAfterTheCalendarsAndBetweenSeasons(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> w.world.setRaceNames(Map.of()));   // no calendars yet
            TestWorld running = named();
            assertThrows(IllegalStateException.class, () -> running.world.setRaceNames(Map.of()));   // not mid-season
        }
        @Test void onARaceWeekendAndNotTooLong(){
            TestWorld w = new TestWorld();
            w.world.setCalendars(w.calendars(2));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setRaceNames(Map.of(w.formula.getId(), Map.of(5, "Nowhere"))));
            assertEquals("Formula doesn't race on weekend 5", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.setRaceNames(Map.of(w.formula.getId(), Map.of(1, "x".repeat(61)))));
        }
        @Test void newCalendarsClearTheNames(){
            TestWorld w = new TestWorld();
            w.world.setCalendars(w.calendars(2));
            w.world.setRaceNames(Map.of(w.formula.getId(), Map.of(1, "Opener")));
            w.world.setCalendars(w.calendars(2));
            assertEquals(Map.of(), w.world.upcomingRaceNames());
        }
        @Test void nextSeasonSuggestsLastSeasonsNames(){
            TestWorld w = named();
            new io.rollingstart.engine.SeasonRunner(new RandomDiceRoller(new Random(1))).finishSeason(w.world);
            w.toStep(5);
            assertEquals(Map.of(w.formula.getId(), Map.of(2, "Lakeside 500")), OffseasonRunner.suggestedRaceNames(w.world));
        }
    }

    @Nested class Saves {
        @Test void namesAreKept(){
            TestWorld w = named();
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals("Lakeside 500", loaded.raceName(w.formula.getId(), YEAR, 2).get());
        }
        @Test void upcomingNamesAreKept(){
            TestWorld w = new TestWorld();
            w.world.setCalendars(w.calendars(2));
            w.world.setRaceNames(Map.of(w.formula.getId(), Map.of(1, "Opener")));
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(Map.of(w.formula.getId(), Map.of(1, "Opener")), loaded.upcomingRaceNames());
        }
        @Test void earlierSavesHaveNone(){
            TestWorld w = named();
            JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
            root.remove("raceNames");
            World loaded = World.restore(new Gson().fromJson(root, WorldSave.class));
            assertEquals("Lakeside", loaded.raceTitle(w.formula.getId(), YEAR, 2));
        }
    }
}
