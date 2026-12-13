package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

// 1.3.1: a series with more race seats than 2-99 can number (a 21-stage Tour with 144 riders,
// karting grids of 100) hands out numbers up to 999; every other series keeps 2-99.
public class BigGridNumbersTest {
    @Test void aBigGridNumbersToNineNineNine(){
        TestWorld w = new TestWorld();
        Series tour = w.world.addSeries("Tour", w.world.addPyramid("Cycling", 0.3).getID(), 1, 40, 3, 5, w.simple.getId(), TestWorld.TEST_LENGTH);
        Team a = w.world.addStartingTeam("A", tour.getId(), w.o(0), Nationality.FRA, 1.5, TestWorld.NEUTRAL);
        w.world.addStartingTeam("B", tour.getId(), w.o(1), Nationality.FRA, 1.5, TestWorld.NEUTRAL);
        w.world.addStartingTeam("C", tour.getId(), w.o(2), Nationality.FRA, 1.5, TestWorld.NEUTRAL);   // 120 seats
        assertEquals(999, w.world.highestCarNumber(tour.getId()));
        assertEquals(99, w.world.highestCarNumber(w.formula.getId()));
        w.world.addSeatContract(w.d(0), a.getId(), ContractType.RACE, YEAR, TestWorld.salaries(1, w.world.minimumSalary(a.getId())), false, false, Optional.empty());
        List<Integer> allowed = w.world.allowedCarNumbers(w.d(0));
        assertEquals(998, allowed.size());
        assertTrue(allowed.contains(999));
        assertEquals(999, w.world.assignCarNumber(w.d(0), 999).getNumber());
    }

    // Classes share their series' numbers, so their cars count together
    @Test void classesCountTogether(){
        TestWorld w = new TestWorld();
        Series tour = w.world.addSeries("Enduro", w.world.addPyramid("Endurance", 0.3).getID(), 1, 20, 3, 5, w.simple.getId(), TestWorld.TEST_LENGTH);
        Series gt = w.world.addClass(tour.getId(), "Proto", "GT", 20, 3, 5, 0.1);
        for(int i = 0; i < 3; i++)
            w.world.addStartingTeam("P" + i, tour.getId(), w.o(i), Nationality.FRA, 1.5, TestWorld.NEUTRAL);
        assertEquals(99, w.world.highestCarNumber(tour.getId()));   // 60 cars
        for(int i = 0; i < 2; i++)
            w.world.addStartingTeam("G" + i, gt.getId(), w.o(i), Nationality.FRA, 1.5, TestWorld.NEUTRAL);
        assertEquals(999, w.world.highestCarNumber(tour.getId()));   // 100 cars
        assertEquals(999, w.world.highestCarNumber(gt.getId()));
    }

    // Ben's endurance series: 92 cars, and the numbers ran out at a mid-season driver change,
    // as drivers who leave keep theirs for the season. Here 98 cars use up 2-99 exactly.
    @Test void numbersGoPastNinetyNineOnceTheyAreUsedUp(){
        TestWorld w = new TestWorld();
        Series big = w.world.addSeries("Big", w.world.addPyramid("Endurance", 0.3).getID(), 1, 14, 3, 7, w.simple.getId(), TestWorld.TEST_LENGTH);
        int number = 2;
        for(int t = 0; t < 7; t++){
            Team team = w.world.addStartingTeam("T" + t, big.getId(), w.o(t % 3), Nationality.FRA, 1.5, TestWorld.NEUTRAL);
            for(int car = 0; car < 14; car++){
                assertEquals(99, w.world.highestCarNumber(big.getId()));
                Driver driver = w.world.addDriver("Crew " + number, 2000, Nationality.FRA, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
                w.world.addSeatContract(driver.getId(), team.getId(), ContractType.RACE, YEAR, TestWorld.salaries(1, w.world.minimumSalary(team.getId())), false, false, Optional.empty());
                w.world.assignCarNumber(driver.getId(), number++);
            }
        }
        assertEquals(999, w.world.highestCarNumber(big.getId()));   // 2-99 are gone: the next one is 100 or more
        assertEquals(99, w.world.highestCarNumber(w.formula.getId()));
    }

    // 99 cars: 98 take 2-99 and only the last goes past them, into 100-199
    @Test void theLowestNumbersGoFirst(){
        TestWorld w = new TestWorld();
        Series big = w.world.addSeries("Big", w.world.addPyramid("Endurance", 0.3).getID(), 1, 33, 3, 5, w.simple.getId(), TestWorld.TEST_LENGTH);
        List<Long> teams = new java.util.ArrayList<>();
        for(int t = 0; t < 3; t++)
            teams.add(w.world.addStartingTeam("T" + t, big.getId(), w.o(t), Nationality.FRA, 1.5, TestWorld.NEUTRAL).getId());
        for(int i = 0; i < 99; i++){
            long driver = w.world.addDriver("Crew " + i, 2000, Nationality.FRA, Gender.MALE, 1.0, TestWorld.NEUTRAL, false).getId();
            w.world.addSeatContract(driver, teams.get(i % 3), ContractType.RACE, YEAR, TestWorld.salaries(1, w.world.minimumSalary(teams.get(i % 3))), false, false, Optional.empty());
        }
        List<Integer> given = new io.rollingstart.engine.CarNumberEngine(new RandomDiceRoller(new java.util.Random(1))).assign(w.world).stream().map(CarNumber::getNumber).sorted().toList();
        assertEquals(99, given.size());
        assertEquals(99, given.get(97));
        assertTrue(given.get(98) >= 100 && given.get(98) <= 199, "" + given.get(98));
    }
}
