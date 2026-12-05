package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.NameGenerator;
import io.rollingstart.engine.RookieGenerator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class NameAndRookieTest {
    private static final NameGenerator NAMES = new NameGenerator();

    @Nested class Names {
        @Test void everyCountryHasAMillionCombinationsForEachGender(){
            for(Nationality nationality : Nationality.values()){
                assertTrue(NAMES.combinations(nationality, false) >= 1_000_000, nationality + " men: " + NAMES.combinations(nationality, false));
                assertTrue(NAMES.combinations(nationality, true) >= 1_000_000, nationality + " women: " + NAMES.combinations(nationality, true));
            }
        }
        @Test void namesHaveAFirstNameAndASurname(){
            RandomDiceRoller dice = new RandomDiceRoller(new Random(1));
            for(Nationality nationality : Nationality.values()){
                String name = NAMES.name(nationality, dice.chance(0.5), dice);
                assertTrue(name.contains(" ") && !name.startsWith(" ") && !name.endsWith(" "), nationality + ": " + name);
            }
        }
        @Test void realDriversAreBlocked(){
            assertTrue(NAMES.isBlocked("Lewis Hamilton"));
            assertTrue(NAMES.isBlocked("max verstappen"));
            assertFalse(NAMES.isBlocked("Zzyzx Qwertyuiop"));
        }
        @Test void generatedNamesAreNeverRealDrivers(){
            RandomDiceRoller dice = new RandomDiceRoller(new Random(2));
            for(int i = 0; i < 2000; i++)
                assertFalse(NAMES.isBlocked(NAMES.name(Nationality.GBR, false, dice)));
        }
        @Test void commonNamesComeUpMoreOften(){
            RandomDiceRoller dice = new RandomDiceRoller(new Random(3));
            Map<String, Integer> surnames = new HashMap<>();
            for(int i = 0; i < 5000; i++){
                String name = NAMES.name(Nationality.GBR, false, dice);
                surnames.merge(name.substring(name.lastIndexOf(' ') + 1), 1, Integer::sum);
            }
            int most = surnames.values().stream().mapToInt(Integer::intValue).max().getAsInt();
            assertTrue(most >= 15, "most common surname appeared " + most + " times in 5000");
            assertTrue(surnames.size() > 1500, surnames.size() + " different surnames");
        }
        @Test void sameDiceSameName(){
            assertEquals(NAMES.name(Nationality.JPN, true, new RandomDiceRoller(new Random(9))), NAMES.name(Nationality.JPN, true, new RandomDiceRoller(new Random(9))));
        }
    }

    @Nested class Rookies {
        private TestWorld offseason(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            return w;
        }
        @Test void atLeastTheMinimum(){
            TestWorld w = offseason();   // 6 open seats, 6 eligible free agents: 0 + 5 buffer, so the minimum of 10
            assertEquals(10, RookieGenerator.rookiesNeeded(w.world));
        }
        @Test void enoughToFillOpenSeatsPlusTheBuffer(){
            TestWorld w = new TestWorld();
            w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(3);
            for(int i = 0; i < 6; i++)
                w.world.retireDriver(w.d(i));
            // 12 seats; 6 junior free agents, but the Junior champion is barred and doesn't count: 12 - 5 + 5
            assertEquals(12, RookieGenerator.rookiesNeeded(w.world));
        }
        @Test void injuredFreeAgentsDontCount(){
            Rules d = Rules.defaults();
            CareerRules noMinimum = new CareerRules(1, 4, 1, 2, 23, 26, 2, 2, 3, 2, 23, 0, 0.10);
            TestWorld w = new TestWorld(new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), noMinimum, d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame()));
            w.signFullGrid();
            w.start(1);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR + 1, 2, AbsenceReason.INJURY);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(7);
            w.signRace(w.d(1), w.t(0), 1);   // re-signings with their own teams
            w.signRace(w.d(2), w.t(1), 1);
            w.signRace(w.d(3), w.t(1), 1);
            w.signRace(w.d(4), w.t(2), 1);
            w.toStep(8);
            // 2 open seats; drivers 0 (injured into next season) and 5 are free: only 5 counts
            assertEquals(2 - 1 + 5, RookieGenerator.rookiesNeeded(w.world));
        }
        @Test void onlyInStepEight(){
            TestWorld w = offseason();
            assertThrows(IllegalStateException.class, () -> new RookieGenerator(new RandomDiceRoller(), NAMES).generate(w.world));
            assertThrows(IllegalStateException.class, () -> new RookieGenerator(new RandomDiceRoller(), NAMES).generate(new TestWorld().world));
        }
        @Test void rookieAttributes(){
            TestWorld w = offseason();
            w.toStep(8);
            RookieGenerator generator = new RookieGenerator(new RandomDiceRoller(new Random(5)), NAMES);
            List<Driver> rookies = new ArrayList<>();
            for(int i = 0; i < 40; i++)
                rookies.addAll(generator.generate(w.world));
            assertEquals(400, rookies.size());
            int women = 0, local = 0, prodigies = 0, mainAges = 0;
            double ratingTotal = 0;
            int ordinary = 0;
            Set<Nationality> localCountries = Set.of(Nationality.GBR, Nationality.CAN, Nationality.USA);   // teams' and tracks' countries
            for(Driver rookie : rookies){
                int age = rookie.ageAtThisTime(YEAR + 1);
                assertTrue(age >= 14 && age <= 16, "age " + age);   // 1.3: rookies are 14-16
                assertEquals(YEAR + 1, rookie.getDebutSeason());
                assertTrue(rookie.getName().contains(" "));
                if(age == 15) mainAges++;
                if(rookie.getGender() == Gender.FEMALE) women++;
                if(localCountries.contains(rookie.getNationality())) local++;
                if(rookie.isProdigy()) prodigies++;
                else { ratingTotal += rookie.getRating(); ordinary++; assertTrue(rookie.getRating() >= 0.5 && rookie.getRating() <= 1.1, "rating " + rookie.getRating()); }
            }
            assertTrue(women > 30 && women < 90, women + " women of 400");             // about 15%
            assertTrue(local > 170 && local < 270, local + " local of 400");            // about half plus chance
            assertTrue(prodigies > 5 && prodigies < 40, prodigies + " prodigies of 400");   // about 5%
            assertTrue(mainAges > 100 && mainAges < 170, mainAges + " aged 15");   // a third
            assertEquals(0.71, ratingTotal / ordinary, 0.05);   // 0.9 at 17, less the 0.1 a year they'd gain by then (0.6 at 14, 0.7 at 15, 0.8 at 16)
        }
    }
}
