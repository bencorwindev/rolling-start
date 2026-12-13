package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.3: kart and motorbike series and tracks. The basic world plus a Karting pyramid (0.5) with
// Karts (tier 1, one team) and a Bikes pyramid (0.4) with Bikes (tier 1, one team), a kart
// track and a motorbike track.
public class DisciplineTest {
    private static final class Worlds {
        final TestWorld w = new TestWorld();
        final Series karts, bikes;
        final Team kartTeam, bikeTeam;
        final Track kartTrack, bikeTrack;
        Worlds(){
            karts = w.world.addSeries("Karts", w.world.addPyramid("Karting", 0.5).getID(), 1, 2, 3, 5, w.simple.getId(), TestWorld.TEST_LENGTH);
            bikes = w.world.addSeries("Bikes", w.world.addPyramid("Bikes", 0.4).getID(), 1, 2, 3, 5, w.simple.getId(), TestWorld.TEST_LENGTH);
            w.world.changeDiscipline(karts.getId(), Discipline.KART);
            w.world.changeDiscipline(bikes.getId(), Discipline.MOTORBIKE);
            kartTeam = w.world.addStartingTeam("Kart 0", karts.getId(), w.o(0), Nationality.ITA, 1.5, TestWorld.NEUTRAL);
            bikeTeam = w.world.addStartingTeam("Bike 0", bikes.getId(), w.o(1), Nationality.ESP, 1.5, TestWorld.NEUTRAL);
            kartTrack = w.world.addTrack("Kartodromo", Nationality.ITA, TrackType.ROAD, 1_200, Discipline.KART);
            bikeTrack = w.world.addTrack("Motorland", Nationality.ESP, TrackType.ROAD, 5_000, Discipline.MOTORBIKE);
        }
        void sign(long driverId, long teamId){
            w.world.addSeatContract(driverId, teamId, ContractType.RACE, YEAR, TestWorld.salaries(1, w.world.minimumSalary(teamId)), false, false, Optional.empty());
        }
        void calendars(List<Long> formula, List<Long> kart, List<Long> bike){
            w.world.setCalendars(Map.of(w.formula.getId(), formula, karts.getId(), kart, bikes.getId(), bike));
        }
    }

    @Nested class Tracks {
        @Test void eachSeriesRacesWhereItCan(){
            Worlds x = new Worlds();
            long road = x.w.road.getId(), kart = x.kartTrack.getId(), bike = x.bikeTrack.getId();
            x.calendars(List.of(road), List.of(kart), List.of(bike, road));   // bikes race at circuits too
            Exception e = assertThrows(IllegalArgumentException.class, () -> x.calendars(List.of(kart), List.of(kart), List.of(bike)));
            assertEquals("Formula races cars, so it can't race at Kartodromo (a kart track)", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> x.calendars(List.of(road), List.of(road), List.of(bike)));
            assertThrows(IllegalArgumentException.class, () -> x.calendars(List.of(bike), List.of(kart), List.of(bike)));
        }
        @Test void builtForIsFixedOnceOnACalendar(){
            Worlds x = new Worlds();
            x.w.world.changeTrackDiscipline(x.w.oval.getId(), Discipline.MOTORBIKE);
            assertEquals(Discipline.MOTORBIKE, x.w.oval.getDiscipline());
            x.calendars(List.of(x.w.road.getId()), List.of(x.kartTrack.getId()), List.of(x.bikeTrack.getId()));
            assertThrows(IllegalArgumentException.class, () -> x.w.world.changeTrackDiscipline(x.kartTrack.getId(), Discipline.CAR));
        }
        @Test void kartsAndBikesLapSlower(){
            Worlds x = new Worlds();
            double car = x.w.world.getRules().timing().lapMillis(5_000, TrackType.ROAD, 1);
            assertEquals(car / 0.35, x.w.world.lapMillisFor(x.karts.getId(), x.w.road, YEAR), 1e-6);
            assertEquals(car / 0.8, x.w.world.lapMillisFor(x.bikes.getId(), x.w.road, YEAR), 1e-6);
            assertEquals(car, x.w.world.lapMillisFor(x.w.formula.getId(), x.w.road, YEAR), 1e-6);
        }
    }

    @Nested class Series_ {
        @Test void aClassRacesWhatItsSeriesRaces(){
            Worlds x = new Worlds();
            Series cadet = x.w.world.addClass(x.karts.getId(), "Senior", "Cadet", 1, 3, 4, 0.05);
            assertEquals(Discipline.KART, x.w.world.discipline(cadet.getId()));
            assertThrows(IllegalArgumentException.class, () -> x.w.world.changeDiscipline(cadet.getId(), Discipline.CAR));
            assertEquals(Discipline.CAR, x.w.world.discipline(x.w.formula.getId()));
        }
    }

    @Nested class Careers {
        @Test void kartingFeedsEverything(){
            Worlds x = new Worlds();
            long karter = x.w.d(0);
            x.sign(karter, x.kartTeam.getId());
            assertTrue(x.w.world.mayRaceIn(karter, x.w.formula.getId()));
            assertTrue(x.w.world.mayRaceIn(karter, x.bikes.getId()));
            Series junior = x.w.addJunior();
            assertTrue(x.w.world.mayRaceIn(karter, junior.getId()));   // a tier-1 kart seat doesn't keep anyone out of junior car series
        }
        @Test void carsAndBikesDontMixAndNobodyGoesBackToKarts(){
            Worlds x = new Worlds();
            long car = x.w.d(0), bike = x.w.d(1);
            x.sign(car, x.w.t(0));
            x.sign(bike, x.bikeTeam.getId());
            assertFalse(x.w.world.mayRaceIn(car, x.bikes.getId()));
            assertFalse(x.w.world.mayRaceIn(car, x.karts.getId()));
            assertFalse(x.w.world.mayRaceIn(bike, x.w.formula.getId()));
            assertTrue(x.w.world.mayRaceIn(x.w.d(2), x.bikes.getId()));   // never held a seat
        }
        @Test void standInsFollowItToo(){   // 1.3.1: an academy driver who has raced cars doesn't fill in at a kart team
            Worlds x = new Worlds();
            long car = x.w.world.addDriver("Car kid", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false).getId();
            long newcomer = x.w.world.addDriver("New kid", 2009, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false).getId();
            x.w.world.addAcademyContract(car, x.w.o(0));
            x.w.world.addAcademyContract(newcomer, x.w.o(0));
            x.sign(car, x.w.t(0));
            assertFalse(x.w.world.canStandIn(car, x.kartTeam.getId(), YEAR, 1, false));
            assertTrue(x.w.world.canStandIn(newcomer, x.kartTeam.getId(), YEAR, 1, false));
        }
        @Test void contractsCheckItToo(){
            Worlds x = new Worlds();
            x.sign(x.w.d(1), x.bikeTeam.getId());
            Exception e = assertThrows(IllegalArgumentException.class, () -> x.w.world.addSeatContract(x.w.d(1), x.w.t(0), ContractType.RACE, YEAR,
                TestWorld.salaries(1, x.w.world.minimumSalary(x.w.t(0))), false, false, Optional.empty()));
            assertEquals("Driver " + x.w.d(1) + " has raced motorbikes in Bikes, so can't race cars in Formula", e.getMessage());
        }
    }

    @Nested class Saves {
        @Test void seriesAndTracksKeepTheirDiscipline(){
            Worlds x = new Worlds();
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(x.w.world.toSave()), WorldSave.class));
            assertEquals(Discipline.KART, loaded.series(x.karts.getId()).getDiscipline());
            assertEquals(Discipline.MOTORBIKE, loaded.track(x.bikeTrack.getId()).getDiscipline());
            assertEquals(Discipline.CAR, loaded.track(x.w.road.getId()).getDiscipline());
        }
        @Test void carsAndCircuitsSaveNothing(){
            JsonObject root = JsonParser.parseString(new Gson().toJson(new TestWorld().world.toSave())).getAsJsonObject();
            for(JsonElement s : root.getAsJsonArray("series"))
                assertNull(s.getAsJsonObject().get("discipline"));
            for(JsonElement t : root.getAsJsonArray("tracks"))
                assertNull(t.getAsJsonObject().get("discipline"));
        }
        @Test void formatTwelveSavesGetTheSpeeds(){
            JsonObject root = JsonParser.parseString(new Gson().toJson(new TestWorld().world.toSave())).getAsJsonObject();
            root.addProperty("format", 12);
            JsonObject timing = root.getAsJsonObject("rules").getAsJsonObject("timing");
            timing.remove("kartSpeedFactor");
            timing.remove("motorbikeSpeedFactor");
            SaveUpgrades.upgrade(root, new Gson());
            World loaded = World.restore(new Gson().fromJson(root, WorldSave.class));
            assertEquals(0.35, loaded.getRules().timing().kartSpeedFactor());
            assertEquals(0.8, loaded.getRules().timing().motorbikeSpeedFactor());
        }
    }
}
