package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.4: a track can have several layouts, each raced and kept like a track of its own.
// Lakeside is the test world's road track (Canada, 5 km).
public class TrackLayoutsTest {
    private static World reload(World world){
        return World.restore(new Gson().fromJson(new Gson().toJson(world.toSave()), WorldSave.class));
    }

    private static TestWorld afterASeason(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(2);
        w.runRound();
        w.runRound();
        w.world.closeSeason(new RandomDiceRoller(new java.util.Random(1)));
        return w;
    }

    @Nested class Adding {
        @Test void aLayoutIsNamedAfterItsTrack(){
            TestWorld w = new TestWorld();
            Track oval = w.world.addLayout(w.road.getId(), " Oval ", TrackType.OVAL, 2_500, Discipline.CAR);
            assertEquals("Lakeside (Oval)", oval.getName());
            assertEquals("Lakeside", w.road.getName());
            assertEquals(Nationality.CAN, oval.getCountry());
            assertTrue(oval.isLayout());
            assertFalse(w.road.isLayout());
            assertEquals(List.of(w.road, oval), w.world.layoutsOf(oval.getId()));
            w.world.renameTrack(w.road.getId(), "Lakeside Park");
            assertEquals("Lakeside Park (Oval)", oval.getName());
        }
        @Test void namesAreUniqueWithinATrack(){
            TestWorld w = new TestWorld();
            Track oval = w.world.addLayout(w.road.getId(), "Oval", TrackType.OVAL, 2_500, Discipline.CAR);
            assertThrows(IllegalArgumentException.class, () -> w.world.addLayout(w.road.getId(), "oval", TrackType.OVAL, 1_500, Discipline.CAR));
            assertThrows(IllegalArgumentException.class, () -> w.world.addLayout(w.road.getId(), " ", TrackType.OVAL, 1_500, Discipline.CAR));
            assertThrows(IllegalArgumentException.class, () -> w.world.renameLayout(w.road.getId(), "Oval"));   // the main layout's own name counts
            w.world.renameLayout(w.road.getId(), "Grand Prix");
            assertEquals("Lakeside", w.road.getName());   // it's only shown on the track's page
            w.world.renameLayout(oval.getId(), "Speedway");
            assertEquals("Lakeside (Speedway)", oval.getName());
            assertThrows(IllegalArgumentException.class, () -> w.world.renameLayout(oval.getId(), ""));
            w.world.renameLayout(w.road.getId(), "");
            assertEquals(Optional.empty(), w.road.getLayoutName());
        }
        @Test void noLayoutsOfLayouts(){
            TestWorld w = new TestWorld();
            Track oval = w.world.addLayout(w.road.getId(), "Oval", TrackType.OVAL, 2_500, Discipline.CAR);
            assertThrows(IllegalArgumentException.class, () -> w.world.addLayout(oval.getId(), "Inner", TrackType.OVAL, 1_000, Discipline.CAR));
            assertThrows(IllegalArgumentException.class, () -> w.world.renameTrack(oval.getId(), "Elsewhere"));
        }
        @Test void removingAndMovingCountry(){
            TestWorld w = new TestWorld();
            Track oval = w.world.addLayout(w.road.getId(), "Oval", TrackType.OVAL, 2_500, Discipline.CAR);
            assertThrows(IllegalArgumentException.class, () -> w.world.removeTrack(w.road.getId()));
            assertThrows(IllegalArgumentException.class, () -> w.world.changeTrack(oval.getId(), Nationality.USA, TrackType.OVAL, 2_500));
            w.world.changeTrack(w.road.getId(), Nationality.USA, TrackType.ROAD, 5_000);
            assertEquals(Nationality.USA, oval.getCountry());   // the layouts follow
            w.world.changeTrack(oval.getId(), Nationality.USA, TrackType.OVAL, 3_000);
            assertEquals(5_000, w.road.getLengthMetres());
            w.world.removeTrack(oval.getId());
            assertEquals(List.of(w.road), w.world.layoutsOf(w.road.getId()));
        }
        @Test void onlyInSetupAndAtTheAdditionsPause(){
            TestWorld w = afterASeason();
            w.toStep(5);
            assertThrows(IllegalStateException.class, () -> w.world.addLayout(w.road.getId(), "Short", TrackType.ROAD, 2_500, Discipline.CAR));
            assertThrows(IllegalStateException.class, () -> w.world.joinTrack(w.oval.getId(), w.road.getId(), "Oval"));
            assertThrows(IllegalStateException.class, () -> w.world.separateLayout(w.oval.getId()));
        }
    }

    @Nested class Racing {
        // Two series at one track in a season, on different layouts
        @Test void seriesPickTheirLayouts(){
            TestWorld w = new TestWorld();
            Track shortOne = w.world.addLayout(w.road.getId(), "Short", TrackType.ROAD, 2_500, Discipline.CAR);
            Series junior = w.addJunior();
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId()), junior.getId(), List.of(shortOne.getId())));
            assertTrue(w.world.trackUsed(shortOne.getId()));
            assertThrows(IllegalArgumentException.class, () -> w.world.removeTrack(shortOne.getId()));
        }
    }

    @Nested class Joining {
        @Test void pastRacesStayAndItCanBeUndone(){
            TestWorld w = afterASeason();
            w.toStep(4);
            Track gp = w.world.addTrack("Lakeside Grand Prix", Nationality.CAN, TrackType.ROAD, 6_000);
            RaceResult race = w.world.resultsFor(YEAR, w.formula.getId()).get(0);
            int laps = race.getTotalLaps();
            w.world.joinTrack(w.road.getId(), gp.getId(), "Old Course");   // the raced one, into a later track
            assertEquals("Lakeside Grand Prix (Old Course)", w.road.getName());
            assertEquals("Lakeside Grand Prix (Old Course)", w.world.raceTitle(race));
            assertEquals(laps, w.world.totalLapsFor(w.formula.getId(), YEAR, 1));

            World loaded = reload(w.world);   // the main track has the higher ID
            assertEquals("Lakeside Grand Prix (Old Course)", loaded.track(w.road.getId()).getName());
            assertEquals(gp.getId(), loaded.track(w.road.getId()).getMain().getId());
            assertEquals(new Gson().toJson(w.world.toSave()), new Gson().toJson(loaded.toSave()));

            w.world.separateLayout(w.road.getId());
            assertEquals("Lakeside", w.road.getName());
            assertEquals("Lakeside", w.world.raceTitle(race));
            assertThrows(IllegalArgumentException.class, () -> w.world.separateLayout(w.road.getId()));
        }
        @Test void whatCantBeJoined(){
            TestWorld w = new TestWorld();
            Track a = w.world.addTrack("A", Nationality.CAN, TrackType.ROAD, 4_000);
            Track b = w.world.addTrack("B", Nationality.GBR, TrackType.ROAD, 4_000);
            Track c = w.world.addTrack("C", Nationality.CAN, TrackType.ROAD, 4_000);
            assertThrows(IllegalArgumentException.class, () -> w.world.joinTrack(a.getId(), a.getId(), "Same"));
            assertThrows(IllegalArgumentException.class, () -> w.world.joinTrack(b.getId(), a.getId(), "Abroad"));
            w.world.joinTrack(c.getId(), a.getId(), "Club");
            assertThrows(IllegalArgumentException.class, () -> w.world.joinTrack(c.getId(), w.road.getId(), "Twice"));
            assertThrows(IllegalArgumentException.class, () -> w.world.joinTrack(w.road.getId(), c.getId(), "Into a layout"));
            assertThrows(IllegalArgumentException.class, () -> w.world.joinTrack(a.getId(), w.road.getId(), "With layouts"));
            assertThrows(IllegalArgumentException.class, () -> w.world.joinTrack(w.road.getId(), a.getId(), "club"));
        }
    }

    @Nested class Saves {
        @Test void tracksWithoutLayoutsSaveNothingNew(){
            String json = new Gson().toJson(new TestWorld().world.toSave());
            assertFalse(json.contains("mainTrackId"));
            assertFalse(json.contains("layoutName"));
        }
        @Test void aBrokenLinkIsRefused(){
            TestWorld w = new TestWorld();
            Track oval = w.world.addLayout(w.road.getId(), "Oval", TrackType.OVAL, 2_500, Discipline.CAR);
            String json = new Gson().toJson(w.world.toSave());
            String toItself = json.replace("\"mainTrackId\":" + w.road.getId(), "\"mainTrackId\":" + oval.getId());
            String toNothing = json.replace("\"mainTrackId\":" + w.road.getId(), "\"mainTrackId\":99");
            assertThrows(IllegalArgumentException.class, () -> World.restore(new Gson().fromJson(toItself, WorldSave.class)));
            assertThrows(IllegalArgumentException.class, () -> World.restore(new Gson().fromJson(toNothing, WorldSave.class)));
        }
    }
}
