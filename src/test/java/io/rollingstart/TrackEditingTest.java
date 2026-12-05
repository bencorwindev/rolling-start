package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.3: tracks can be renamed (setup, additions and calendars pauses), reconfigured (setup and
// additions pause, from the coming season) and removed if never on a calendar. Formula races
// twice at Lakeside (Canada, road, 5 km) in the first season.
public class TrackEditingTest {
    private static TestWorld afterASeason(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(2);
        w.runRound();
        w.runRound();
        w.world.closeSeason(new RandomDiceRoller(new java.util.Random(1)));
        return w;
    }

    @Nested class Names {
        @Test void inSetupANameIsReplaced(){
            TestWorld w = new TestWorld();
            w.world.renameTrack(w.road.getId(), "Lakeside Park");
            assertEquals("Lakeside Park", w.road.getName());
            assertEquals(List.of(), w.road.getEarlierNames());
        }
        @Test void pastRacesKeepTheOldName(){
            TestWorld w = afterASeason();
            w.toStep(4);
            w.world.renameTrack(w.road.getId(), "Lakeside Park");
            assertEquals("Lakeside", w.world.raceTitle(w.world.resultsFor(YEAR, w.formula.getId()).get(0)));
            assertEquals("Lakeside", w.road.getName(YEAR));
            assertEquals("Lakeside Park", w.road.getName(YEAR + 1));
        }
        @Test void alsoAtTheCalendarsPauseButNotMidSeason(){
            TestWorld w = afterASeason();
            w.toStep(5);
            w.world.renameTrack(w.road.getId(), "Lakeside Park");
            assertEquals("Lakeside Park", w.road.getName());
            TestWorld running = new TestWorld();
            running.signFullGrid();
            running.start(2);
            assertThrows(IllegalStateException.class, () -> running.world.renameTrack(running.road.getId(), "Elsewhere"));
        }
    }

    @Nested class Layouts {
        @Test void fromTheComingSeasonOnly(){
            TestWorld w = afterASeason();
            int lapsBefore = w.world.resultsFor(YEAR, w.formula.getId()).get(0).getTotalLaps();
            w.toStep(4);
            w.world.changeTrack(w.road.getId(), Nationality.USA, TrackType.STREET, 3_000);
            assertEquals(new Track.Layout(Nationality.CAN, TrackType.ROAD, 5_000), w.road.layout(YEAR));
            assertEquals(TrackType.STREET, w.road.getTrackType());
            assertEquals(3_000, w.road.getLengthMetres(YEAR + 1));
            assertEquals(lapsBefore, w.world.totalLapsFor(w.formula.getId(), YEAR, 1));   // the past race at its old length
            assertEquals(lapsBefore, w.world.resultsFor(YEAR, w.formula.getId()).get(0).getTotalLaps());
        }
        @Test void changingBackBeforeASeasonDropsTheChange(){
            TestWorld w = afterASeason();
            w.toStep(4);
            w.world.changeTrack(w.road.getId(), Nationality.CAN, TrackType.ROAD, 5_500);
            w.world.changeTrack(w.road.getId(), Nationality.CAN, TrackType.ROAD, 5_000);
            assertEquals(List.of(), w.road.getEarlierLayouts());
            assertThrows(IllegalArgumentException.class, () -> w.world.changeTrack(w.road.getId(), Nationality.CAN, TrackType.ROAD, 5_000));   // nothing to change
        }
        @Test void notAtTheCalendarsPause(){
            TestWorld w = afterASeason();
            w.toStep(5);
            assertThrows(IllegalStateException.class, () -> w.world.changeTrack(w.road.getId(), Nationality.GBR, TrackType.OVAL, 5_000));
        }
    }

    @Nested class Removing {
        @Test void onlyATrackNeverOnACalendar(){
            TestWorld w = afterASeason();
            w.toStep(4);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.removeTrack(w.road.getId()));
            assertEquals("Lakeside has been on a calendar, so it can't be removed", e.getMessage());
            assertFalse(w.world.trackUsed(w.oval.getId()));
            w.world.removeTrack(w.oval.getId());
            assertEquals(1, w.world.tracks().size());
        }
        @Test void notWhileOnTheComingCalendars(){
            TestWorld w = new TestWorld();
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.oval.getId())));
            assertTrue(w.world.trackUsed(w.oval.getId()));
            assertThrows(IllegalArgumentException.class, () -> w.world.removeTrack(w.oval.getId()));
        }
        @Test void aRemovedTrackLeavesAGap(){
            TestWorld w = new TestWorld();
            Track a = w.world.addTrack("A", Nationality.GBR, TrackType.ROAD, 4_000);
            Track b = w.world.addTrack("B", Nationality.GBR, TrackType.ROAD, 4_000);
            w.world.removeTrack(a.getId());
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals("B", loaded.track(b.getId()).getName());
            assertEquals(b.getId() + 1, loaded.addTrack("C", Nationality.GBR, TrackType.OVAL, 2_000).getId());
        }
    }

    @Nested class Saves {
        @Test void historyIsKept(){
            TestWorld w = afterASeason();
            w.toStep(4);
            w.world.renameTrack(w.road.getId(), "Lakeside Park");
            w.world.changeTrack(w.road.getId(), Nationality.GBR, TrackType.STREET, 4_200);
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            Track road = loaded.track(w.road.getId());
            assertEquals("Lakeside", road.getName(YEAR));
            assertEquals("Lakeside Park", road.getName());
            assertEquals(TrackType.ROAD, road.getTrackType(YEAR));
            assertEquals(4_200, road.getLengthMetres());
        }
        @Test void unchangedTracksSaveNoHistory(){
            TestWorld w = new TestWorld();
            assertFalse(new Gson().toJson(w.world.toSave()).contains("earlierLayouts"));
        }
    }
}
