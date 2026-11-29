package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.CarNumberEngine;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class CosmeticsTest {
    @TempDir Path dir;

    private static Driver add(TestWorld w, String name){
        Driver driver = w.world.addDriver(name, 2000, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
        w.drivers.add(driver);
        return driver;
    }
    private static Rules numberOneChance(double chance){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(), d.market(), d.economy(), d.academy(), d.midSeason(), new CarNumberRules(chance), d.hallOfFame());
    }
    // One season played with driver 0 the champion; the grid re-signs and the offseason reaches step 12
    private static TestWorld atStepTwelve(Rules rules){
        TestWorld w = new TestWorld(rules);
        w.signFullGrid();
        w.start(1);
        w.runRound(0, 1, 2, 3, 4, 5);
        w.world.closeSeason(new FixedDiceRoller());
        w.signFullGrid();
        w.toStep(12);
        return w;
    }

    @Nested class DriverCodes {
        @Test void fromTheSurname(){
            TestWorld w = new TestWorld();
            assertEquals("HAM", add(w, "Lewis Hamilton").getCode());
            assertEquals("HAI", add(w, "Hans Hamilton").getCode());   // HAM is taken
            assertEquals("RAI", add(w, "Kimi Räikkönen").getCode());
            assertEquals("LIB", add(w, "Bo Li").getCode());
        }
        @Test void uniqueAndEditable(){
            TestWorld w = new TestWorld();
            Driver lewis = add(w, "Lewis Hamilton");
            Driver hans = add(w, "Hans Hamilton");
            w.world.changeDriverCode(hans.getId(), "HHA");
            assertEquals("HHA", hans.getCode());
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.changeDriverCode(hans.getId(), "HAM"));
            assertEquals("Another active driver already uses HAM", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.changeDriverCode(lewis.getId(), "ham"));
            assertThrows(IllegalArgumentException.class, () -> w.world.changeDriverCode(lewis.getId(), "HAMI"));
            w.world.changeDriverCode(lewis.getId(), "HAM");   // keeping your own code is fine
        }
    }

    @Nested class Abbreviations {
        @Test void fromTheName(){
            TestWorld w = new TestWorld();
            assertEquals("WOR", w.pyramid.getAbbreviation());
            assertEquals("FOR", w.formula.getAbbreviation());
            Pyramid sprint = w.world.addPyramid("Sprint Racing League", 0.5);
            assertEquals("SRL", sprint.getAbbreviation());
            assertEquals("FOR2", w.world.addSeries("Formula", sprint.getID(), 1, 2, 3, 5, w.simple.getId(), RaceLength.laps(10)).getAbbreviation());
        }
        @Test void uniqueAndEditable(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            w.world.changeSeriesAbbreviation(junior.getId(), "F2");
            assertEquals("F2", junior.getAbbreviation());
            assertThrows(IllegalArgumentException.class, () -> w.world.changeSeriesAbbreviation(junior.getId(), "FOR"));
            assertThrows(IllegalArgumentException.class, () -> w.world.changeSeriesAbbreviation(junior.getId(), "F"));
            assertThrows(IllegalArgumentException.class, () -> w.world.changeSeriesAbbreviation(junior.getId(), "F-2"));
            w.world.changePyramidAbbreviation(w.pyramid.getID(), "WRLD");
            assertEquals("WRLD", w.pyramid.getAbbreviation());
        }
    }

    @Nested class CarNumbers {
        @Test void anyFreeNumberTwoToNinetyNineAtFirst(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            List<Integer> allowed = w.world.allowedCarNumbers(w.d(0));
            assertEquals(98, allowed.size());
            assertFalse(allowed.contains(1));
            w.world.assignCarNumber(w.d(0), 44);
            assertFalse(w.world.allowedCarNumbers(w.d(1)).contains(44));   // unique within the series
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.assignCarNumber(w.d(1), 44));
            assertTrue(e.getMessage().startsWith("Driver 1 can't take number 44"));
            assertThrows(IllegalArgumentException.class, () -> w.world.assignCarNumber(w.d(1), 100));
            assertThrows(IllegalStateException.class, () -> w.world.assignCarNumber(w.d(0), 45));   // already numbered
        }
        @Test void uniqueOnlyWithinASeries(){
            TestWorld w = new TestWorld();
            w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            w.world.assignCarNumber(w.d(0), 7);
            assertTrue(w.world.allowedCarNumbers(w.d(6)).contains(7));
        }
        @Test void theSeasonNeedsEveryNumber(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.world.setCalendars(w.calendars(1));
            Exception e = assertThrows(IllegalStateException.class, w.world::startSeason);
            assertEquals("Every race driver needs a car number first; driver 0 has none", e.getMessage());
        }
        @Test void driversKeepTheirNumberAndOnlyTheChampionMayTakeOne(){
            TestWorld w = atStepTwelve(Rules.defaults());
            int own = w.world.personalNumber(w.d(0)).getAsInt();
            int teammate = w.world.personalNumber(w.d(1)).getAsInt();
            assertEquals(List.of(1, own), w.world.allowedCarNumbers(w.d(0)));   // driver 0 is the defending champion
            assertEquals(List.of(teammate), w.world.allowedCarNumbers(w.d(1)));
            assertThrows(IllegalArgumentException.class, () -> w.world.assignCarNumber(w.d(1), 1));
        }
        // 1.1: number 1 is for the series the champion won. Driver 0 wins Formula, then moves
        // to the top series of another pyramid, where they race under their own number.
        @Test void aChampionWhoChangesSeriesKeepsTheirOwnNumber(){
            TestWorld w = new TestWorld(numberOneChance(1.0));
            Pyramid stock = w.world.addPyramid("Stock", 0.5);
            Series cup = w.world.addSeries("Cup", stock.getID(), 1, 1, 3, 4, w.simple.getId(), TestWorld.TEST_LENGTH);
            List<Long> cupTeams = new java.util.ArrayList<>();
            for(int i = 0; i < 3; i++){
                Organization owner = w.world.addOrganization("Stock Org " + i, ManagementStyle.NEUTRAL, 10_000_000);
                cupTeams.add(w.world.addStartingTeam("Cup " + i, cup.getId(), owner.getId(), Nationality.USA, 1.3, TestWorld.NEUTRAL).getId());
            }
            List<Driver> cupDrivers = List.of(add(w, "Cup A"), add(w, "Cup B"), add(w, "Cup C"));
            Driver spare = add(w, "Spare");
            w.signFullGrid();
            for(int i = 0; i < 3; i++)
                w.signRace(cupDrivers.get(i).getId(), cupTeams.get(i), 1);
            w.start(1);
            w.runRound(Map.of(w.formula.getId(), new long[]{w.d(0), w.d(1), w.d(2), w.d(3), w.d(4), w.d(5)},
                cup.getId(), new long[]{cupDrivers.get(0).getId(), cupDrivers.get(1).getId(), cupDrivers.get(2).getId()}));
            w.world.closeSeason(new FixedDiceRoller());
            int own = w.world.personalNumber(w.d(0)).getAsInt();
            w.signRace(w.d(0), cupTeams.get(0), 1);   // the Formula champion moves to the Cup
            w.signRace(cupDrivers.get(1).getId(), cupTeams.get(1), 1);
            w.signRace(cupDrivers.get(2).getId(), cupTeams.get(2), 1);
            w.signRace(spare.getId(), w.t(0), 1);
            for(int i = 1; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.toStep(12);
            assertTrue(w.world.isDefendingChampion(w.d(0)));
            assertFalse(w.world.isDefendingChampion(w.d(0), cup.getId()));
            assertEquals(List.of(own), w.world.allowedCarNumbers(w.d(0)));
            assertTrue(w.world.allowedCarNumbers(cupDrivers.get(1).getId()).stream().noneMatch(n -> n == 1));
        }
        // Junior driver 6 raced as number 7 and moves up to the formula, where driver 0 keeps 7
        @Test void aTakenNumberMeansANewOne(){
            TestWorld w = new TestWorld();
            w.addJunior();
            Driver spare = add(w, "Spare");   // fills the Junior seat (Formula drivers can't drop down)
            w.signFullGrid();
            w.signJuniorGrid();
            w.world.assignCarNumber(w.d(0), 7);
            w.world.assignCarNumber(w.d(6), 7);
            w.start(1);
            w.runRound(0, 1, 2, 3, 4, 5);
            w.world.closeSeason(new FixedDiceRoller());
            w.toStep(10);
            for(int i = 0; i < 5; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.signRace(w.d(6), w.t(2), 1);
            for(int i = 0; i < 5; i++)
                w.signRace(w.d(7 + i), w.t(3 + i / 2), 1);
            w.signRace(spare.getId(), w.t(5), 1);
            w.toStep(12);
            w.world.assignCarNumber(w.d(0), 7);
            List<Integer> allowed = w.world.allowedCarNumbers(w.d(6));
            assertFalse(allowed.contains(7));
            assertTrue(allowed.size() > 90);
        }
        @Test void onlyBeforeTheSeasonOrWithAMidSeasonSigning(){
            TestWorld w = TestWorld.strugglingDriverOne();
            assertThrows(IllegalArgumentException.class, () -> w.world.allowedCarNumbers(w.d(6)));   // no seat
            w.world.terminateContract(w.world.raceContractOf(w.d(1), YEAR + 1, 3).get().getId(), ContractEndReason.DROPPED);
            w.signRace(w.d(6), w.t(0), 1);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.setLineups(Map.of()));
            assertEquals("Driver 6 was signed this season and needs a car number first", e.getMessage());
            new CarNumberEngine(new RandomDiceRoller(new Random(1))).assign(w.world);
            assertTrue(w.world.carNumber(w.d(6), w.formula.getId(), YEAR + 1).isPresent());
        }
        @Test void notInTheMiddleOfAnOffseason(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.runRound(0, 1, 2, 3, 4, 5);
            w.world.closeSeason(new FixedDiceRoller());
            w.signFullGrid();   // at step 10
            assertThrows(IllegalStateException.class, () -> w.world.allowedCarNumbers(w.d(0)));
            assertEquals(List.of(), w.world.driversNeedingCarNumbers());
        }
    }

    @Nested class Engine {
        @Test void numbersEveryoneUniquely(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            List<CarNumber> numbers = new CarNumberEngine(new RandomDiceRoller(new Random(3))).assign(w.world);
            assertEquals(6, numbers.size());
            Set<Integer> used = new HashSet<>();
            for(CarNumber n : numbers){
                assertTrue(used.add(n.getNumber()));
                assertTrue(n.getNumber() >= 2 && n.getNumber() <= 99);
            }
        }
        @Test void championsTakeOneByChoice(){
            TestWorld always = atStepTwelve(numberOneChance(1.0));
            new CarNumberEngine(new RandomDiceRoller(new Random(4))).assign(always.world);
            assertEquals(1, always.world.carNumber(always.d(0), always.formula.getId(), YEAR + 1).get().getNumber());
            assertNotEquals(1, always.world.personalNumber(always.d(0)).getAsInt());   // their own number waits for them

            TestWorld never = atStepTwelve(numberOneChance(0.0));
            int own = never.world.personalNumber(never.d(0)).getAsInt();
            new CarNumberEngine(new RandomDiceRoller(new Random(4))).assign(never.world);
            assertEquals(own, never.world.carNumber(never.d(0), never.formula.getId(), YEAR + 1).get().getNumber());
        }
        @Test void everyoneKeepsTheirNumber(){
            TestWorld w = atStepTwelve(numberOneChance(0.0));
            int[] before = new int[6];
            for(int i = 0; i < 6; i++)
                before[i] = w.world.personalNumber(w.d(i)).getAsInt();
            new CarNumberEngine(new RandomDiceRoller(new Random(5))).assign(w.world);
            for(int i = 0; i < 6; i++)
                assertEquals(before[i], w.world.carNumber(w.d(i), w.formula.getId(), YEAR + 1).get().getNumber());
        }
    }

    @Nested class StandIns {
        // A reserve with no number of their own races under the injured driver's number
        @Test void borrowTheCarsNumberWithoutOneOfTheirOwn(){
            TestWorld w = new TestWorld();
            Driver reserve = add(w, "Stand In");
            w.signFullGrid();
            w.signReserve(reserve.getId(), w.t(0));
            w.start(1);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            w.setLineups(Map.of(w.t(0), List.of(OptionalLong.of(reserve.getId()), OptionalLong.of(w.d(1)))));
            int injured = w.world.carNumber(w.d(0), w.formula.getId(), YEAR).get().getNumber();
            int teammate = w.world.carNumber(w.d(1), w.formula.getId(), YEAR).get().getNumber();
            assertEquals(List.of(OptionalInt.of(injured), OptionalInt.of(teammate)), w.world.lineupNumbers(w.t(0), YEAR, 1));
        }
    }

    @Nested class Saving {
        @Test void labelsAndNumbersSurviveASave() throws Exception {
            TestWorld w = new TestWorld();
            w.world.changeDriverCode(w.d(0), "ACE");
            w.world.changeSeriesAbbreviation(w.formula.getId(), "F1");
            w.signFullGrid();
            w.world.assignCarNumber(w.d(0), 33);
            WorldStore store = new JsonWorldStore();
            Path file = dir.resolve("career.gz");
            store.save(w.world, file);
            World loaded = store.load(file);
            assertEquals("ACE", loaded.driver(w.d(0)).getCode());
            assertEquals("F1", loaded.series(w.formula.getId()).getAbbreviation());
            assertEquals("WOR", loaded.pyramid(w.pyramid.getID()).getAbbreviation());
            assertEquals(33, loaded.carNumber(w.d(0), w.formula.getId(), YEAR).get().getNumber());
            assertEquals(OptionalInt.of(33), loaded.personalNumber(w.d(0)));
        }
    }
}
