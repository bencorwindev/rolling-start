package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class OffseasonStepsTest {
    private static TestWorld offseason(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(1);
        w.runRound();
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        return w;
    }

    @Nested class Steps {
        @Test void closingStartsStepOne(){
            TestWorld w = offseason();
            assertEquals(1, w.world.offseasonStep());
        }
        @Test void stepsGoForwardToTwelve(){
            TestWorld w = offseason();
            new io.rollingstart.engine.FinanceEngine(new RandomDiceRoller(new Random(0))).settle(w.world);
            for(int step = 2; step <= 12; step++){
                if(step == 5)
                    w.world.planNewTeams(TestWorld.NO_EXPANSION);
                if(step == 6)
                    w.world.setCalendars(w.calendars(1));
                if(step == 11)
                    new io.rollingstart.engine.MarketEngine(new RandomDiceRoller(new Random(0))).raceMarket(w.world);
                assertEquals(step, w.world.advanceOffseason());
            }
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.advanceOffseason());
            assertEquals("The offseason is at its last step; start the season", e.getMessage());
        }
        @Test void noStepsOutsideAnOffseason(){
            TestWorld w = new TestWorld();
            assertEquals(0, w.world.offseasonStep());
            assertThrows(IllegalStateException.class, () -> w.world.advanceOffseason());
            w.signFullGrid();
            w.start(1);
            assertEquals(0, w.world.offseasonStep());
            assertThrows(IllegalStateException.class, () -> w.world.advanceOffseason());
        }
        @Test void actionsOutsideTheirStepAreRefused(){
            TestWorld w = offseason();
            w.toStep(2);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.retireDriver(w.d(0)));
            assertEquals("Retiring a driver happens in offseason step 3; the offseason is at step 2", e.getMessage());
            w.toStep(3);
            assertThrows(IllegalStateException.class, () -> w.world.changeDriverRating(w.d(0), 2.0));   // step 2 has passed
        }
        @Test void userAdditionsOnlyInStepFour(){
            TestWorld w = offseason();
            assertThrows(IllegalStateException.class, () -> w.world.addTrack("Harbour", Nationality.MCO, TrackType.STREET, 3300));
            w.toStep(4);
            w.world.addTrack("Harbour", Nationality.MCO, TrackType.STREET, 3300);
            w.world.addPyramid("Second", 0.6);
            w.world.addOrganization("Newcomers", ManagementStyle.NEUTRAL, 1_000_000);
            w.toStep(5);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addOrganization("Late", ManagementStyle.NEUTRAL, 0));
            assertEquals("Adding an organization happens in offseason step 4; the offseason is at step 5", e.getMessage());
        }
        @Test void setupIsFree(){
            TestWorld w = new TestWorld();
            assertDoesNotThrow(() -> w.world.addTrack("Harbour", Nationality.MCO, TrackType.STREET, 3300));
            assertDoesNotThrow(() -> w.world.addDriver("Extra", 2000, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
        }
        @Test void rookiesInStepEightAndAcademiesInStepNine(){
            TestWorld w = offseason();
            assertThrows(IllegalStateException.class, () -> w.world.addDriver("Rookie", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.toStep(8);
            Driver rookie = w.world.addDriver("Rookie", 2008, Nationality.GBR, Gender.FEMALE, 1.0, TestWorld.NEUTRAL, false);
            assertThrows(IllegalStateException.class, () -> w.world.addAcademyContract(rookie.getId(), w.o(0)));
            w.toStep(9);
            assertDoesNotThrow(() -> w.world.addAcademyContract(rookie.getId(), w.o(0)));
        }
    }

    @Nested class Calendars {
        @Test void setInStepFiveAndUsedAtTheStart(){
            TestWorld w = offseason();
            Map<Long, List<Long>> calendars = Map.of(w.formula.getId(), List.of(w.oval.getId(), w.road.getId(), w.road.getId()));
            assertThrows(IllegalStateException.class, () -> w.world.setCalendars(calendars));
            w.toStep(5);
            w.world.setCalendars(calendars);
            assertEquals(Optional.of(Map.of(w.formula.getId(), List.of(w.oval.getId(), w.road.getId(), w.road.getId()))), w.world.upcomingCalendars());
            w.signFullGrid();
            w.toStep(12);
            w.numberCars();
            Season season = w.world.startSeason();
            assertEquals(3, season.roundCount());
            assertEquals(0, w.world.offseasonStep());
            assertTrue(w.world.upcomingCalendars().isEmpty());
        }
        @Test void everySeriesNeedsOne(){
            TestWorld w = offseason();
            w.toStep(4);
            Series junior = w.world.addSeries("Junior", w.pyramid.getID(), 2, 2, 3, 5, w.simple.getId(), RaceLength.laps(10));
            w.plan();
            for(int i = 0; i < 3; i++)
                w.world.addRequiredTeam("Junior " + i, junior.getId(), w.o(i), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            w.toStep(5);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(w.calendars(1).entrySet().stream()
                .filter(c -> c.getKey() == w.formula.getId()).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))));
            assertEquals("Every series needs a calendar, and only existing series can have one", e.getMessage());
        }
        @Test void startingNeedsStepTwelveAndCalendars(){
            TestWorld w = offseason();
            w.toStep(5);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.startSeason());
            assertEquals("Starting the season happens in offseason step 12; the offseason is at step 5", e.getMessage());
            assertThrows(IllegalStateException.class, () -> w.world.startSeason(w.calendars(1)));   // the shortcut is for setup only
        }
        @Test void setupNeedsCalendarsToo(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.startSeason());
            assertEquals("Set the calendars before starting the season", e.getMessage());
        }
    }

    @Nested class Contracts {
        @Test void stepSevenOnlyReSigns(){
            TestWorld w = offseason();
            w.toStep(7);
            assertDoesNotThrow(() -> w.signRace(w.d(0), w.t(0), 1));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(1), w.t(1), 1));
            assertEquals("Step 7 only re-signs drivers with the team they had a race contract with last season", e.getMessage());
        }
        @Test void raceMarketThenReserveMarket(){
            TestWorld w = offseason();
            w.toStep(10);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addSeatContract(w.d(0), w.t(1), ContractType.RESERVE, YEAR + 1,
                TestWorld.salaries(1, TestWorld.MIN_RESERVE_SALARY), false, false, Optional.empty()));
            assertEquals("Signing a reserve contract happens in offseason step 11; the offseason is at step 10", e.getMessage());
            w.signRace(w.d(0), w.t(1), 1);
            w.toStep(11);
            assertThrows(IllegalStateException.class, () -> w.world.addSeatContract(w.d(1), w.t(1), ContractType.RACE, YEAR + 1,
                TestWorld.salaries(1, TestWorld.MIN_SALARY), false, false, Optional.empty()));
            // Step 11 signs reserves, though not a driver who already races for the team
            Exception own = assertThrows(IllegalArgumentException.class, () -> w.signReserve(w.d(1), w.t(1)));
            assertEquals("Driver 1 races for Team 1, so can't also be its reserve", own.getMessage());
        }
        @Test void promotionsInTheMarket(){
            TestWorld w = new TestWorld();
            SeatContract two = w.signRace(w.d(0), w.t(0), 2);
            for(int i = 1; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(6);
            assertThrows(IllegalStateException.class, () -> w.world.terminateContract(two.getId(), ContractEndReason.PROMOTED));
            w.toStep(10);
            w.world.terminateContract(two.getId(), ContractEndReason.PROMOTED);
            assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(0), w.t(1), 1));   // same tier: only a step up (1.3)
        }
    }

    @Nested class Saving {
        @TempDir Path dir;

        @Test void stepAndCalendarsSurviveASave() throws Exception {
            TestWorld w = offseason();
            w.toStep(5);
            w.world.setCalendars(w.calendars(2));
            w.toStep(7);
            Path file = dir.resolve("mid.rollingstart");
            new JsonWorldStore().save(w.world, file);
            World loaded = new JsonWorldStore().load(file);
            assertEquals(7, loaded.offseasonStep());
            assertEquals(w.world.upcomingCalendars(), loaded.upcomingCalendars());
        }
    }
}
