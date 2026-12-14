package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.ProgressionEngine;
import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.Specialties;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class ProgressionTest {
    private static double[] halves(int count){
        double[] values = new double[count];
        java.util.Arrays.fill(values, 0.5);   // midpoint: no random change, chances of 0.5 or less fail
        return values;
    }

    // Basic world (drivers born 2000, so 26 in 2026), one race finished in the given order, season closed
    private static TestWorld afterSeason(TestWorld w, long... order){
        w.start(1);
        w.runRound(order);
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        return w;
    }

    @Nested class RuleValues {
        @Test void ageCurve(){
            ProgressionRules rules = ProgressionRules.defaults();
            assertEquals(0.10, rules.ageChange(19, false));
            assertEquals(0.06, rules.ageChange(24, false));
            assertEquals(0.02, rules.ageChange(27, false));
            assertEquals(0.0, rules.ageChange(30, false));
            assertEquals(-0.04, rules.ageChange(33, false));
            assertEquals(-0.08, rules.ageChange(38, false));
        }
        @Test void prodigiesPeakLaterAndGainMore(){
            ProgressionRules rules = ProgressionRules.defaults();
            assertEquals(0.15, rules.ageChange(19, true), 1e-9);    // 0.10 x 1.5
            assertEquals(0.09, rules.ageChange(26, true), 1e-9);    // treated as 24: 0.06 x 1.5
            assertEquals(0.0, rules.ageChange(32, true), 1e-9);     // treated as 30
            assertEquals(-0.04, rules.ageChange(35, true), 1e-9);   // losses aren't multiplied
        }
        @Test void potentialIsTheGainLeftBeforePeak(){
            ProgressionRules rules = ProgressionRules.defaults();
            assertEquals(0.64, rules.potential(19, false), 1e-9);   // 4 x 0.10 + 3 x 0.06 + 3 x 0.02
            assertEquals(0.04, rules.potential(27, false), 1e-9);
            assertEquals(0.0, rules.potential(30, false), 1e-9);
            assertEquals(0.27, rules.potential(26, true), 1e-9);    // treated as 24: 2 x 0.09 + 3 x 0.03
        }
        @Test void contractLengthBands(){
            ContractRules rules = ContractRules.defaults();
            assertEquals(new LengthBand(0, 1, 2), rules.lengthBand(20));
            assertEquals(new LengthBand(23, 2, 3), rules.lengthBand(29));
            assertEquals(new LengthBand(30, 1, 2), rules.lengthBand(33));
            assertEquals(new LengthBand(34, 1, 1), rules.lengthBand(40));
            assertThrows(IllegalArgumentException.class, () -> new LengthBand(20, 3, 2));
        }
        @Test void resultsAreCapped(){
            ProgressionRules rules = ProgressionRules.defaults();
            assertEquals(0.03, rules.resultsChange(3), 1e-9);
            assertEquals(-0.02, rules.resultsChange(-2), 1e-9);
            assertEquals(0.05, rules.resultsChange(9), 1e-9);
            assertEquals(-0.05, rules.resultsChange(-12), 1e-9);
        }
        @Test void retirementChances(){
            RetirementRules rules = RetirementRules.defaults();
            assertEquals(0.0, rules.chance(28, true, false, 23));
            assertEquals(0.05, rules.chance(31, true, false, 23));
            assertEquals(0.35, rules.chance(38, true, false, 23));
            assertEquals(0.60, rules.chance(42, true, false, 23));
            assertEquals(0.15, rules.chance(26, false, false, 23), 1e-9);        // unsigned: 3 years over 23
            assertEquals(0.65, rules.chance(36, false, false, 23), 1e-9);        // 0.15 + capped 0.50
            assertEquals(0.025, rules.chance(31, true, true, 23), 1e-9);         // signed: half
            assertEquals(1.0, rules.chance(45, true, true, 23));                 // forced
            assertEquals(0.0, rules.chance(23, false, false, 23));               // not over the risk age
        }
        @Test void validation(){
            assertThrows(IllegalArgumentException.class, () -> new RetirementRules(List.of(new AgeBand(30, 0.1), new AgeBand(20, 0.2)), 0.05, 0.5, 0.5, 45));
            assertThrows(IllegalArgumentException.class, () -> new RetirementRules(List.of(new AgeBand(0, 1.5)), 0.05, 0.5, 0.5, 45));
            ProgressionRules d = ProgressionRules.defaults();
            assertThrows(IllegalArgumentException.class, () -> new ProgressionRules(d.driverAgeBands(), 0.5, 2, 0.02, 0.01, 0.01, 0.05, 0.1, 1.5, 0.25, 0.15, d.specialtyWeights()));
            assertThrows(IllegalArgumentException.class, () -> new ProgressionRules(d.driverAgeBands(), 1.5, 2, 0.02, 0.01, 0.01, 0.05, 0.1, 1.5, 0.25, 0.15, List.of(0, 1, 1, 1)));
        }
    }

    @Nested class SpecialtyRolls {
        // Weights 4/3/2/1 over 16: 1-4 = 0, 5-7 = +0.1, 8-10 = -0.1, 11-12 = +0.2, 13-14 = -0.2, 15 = +0.3, 16 = -0.3
        @Test void weightedDrawWithRejection(){
            FixedDiceRoller dice = new FixedDiceRoller().rolls(15, 5, 1, 16);   // +0.3 and +0.1 push road past -0.3: rolled again
            TrackAdjustments rolled = Specialties.roll(dice, ProgressionRules.defaults());
            assertEquals(new TrackAdjustments(0, -0.3), rolled);
            assertEquals(0.3, rolled.getAdjustment(TrackType.ROAD));
            assertTrue(dice.isUsedUp());
        }
        @Test void balancedCarsAreMostCommon(){
            RandomDiceRoller dice = new RandomDiceRoller(new Random(2));
            int balanced = 0;
            int extreme = 0;
            for(int i = 0; i < 2000; i++){
                TrackAdjustments rolled = Specialties.roll(dice, ProgressionRules.defaults());
                if(rolled.getAdjustment(TrackType.OVAL) == 0)
                    balanced++;
                if(Math.abs(rolled.getAdjustment(TrackType.OVAL)) == 0.3)
                    extreme++;
            }
            assertTrue(balanced > 2 * extreme, balanced + " balanced vs " + extreme + " extreme");
        }
    }

    @Nested class Ratings {
        @Test void ageChangeWhenResultsMatchExpectations(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            afterSeason(w, 0, 1, 2, 3, 4, 5);
            FixedDiceRoller dice = new FixedDiceRoller().fractions(halves(18));
            w.toStep(2);
            new ProgressionEngine(dice).progress(w.world);
            assertTrue(dice.isUsedUp());                 // six drivers, then three car parts and a pit crew per team
            assertEquals(1.52, w.drivers.get(0).getRating());   // age 26: +0.02
            assertEquals(1.02, w.drivers.get(5).getRating());
        }
        @Test void teamsDriftTowardTheCenter(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            afterSeason(w, 0, 1, 2, 3, 4, 5);
            w.toStep(2);
            new ProgressionEngine(new FixedDiceRoller().fractions(halves(18))).progress(w.world);
            assertEquals(1.5, w.teams.get(0).getRating());
            assertEquals(1.41, w.teams.get(1).getRating());     // 1.4 + 0.10 x 0.1 (1.3.1: 10% a season, was 25%)
            assertEquals(1.32, w.teams.get(2).getRating());
        }
        @Test void resultsAgainstExpectations(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            afterSeason(w, 5, 4, 3, 2, 1, 0);
            w.toStep(2);
            new ProgressionEngine(new FixedDiceRoller().fractions(halves(18))).progress(w.world);
            assertEquals(1.47, w.drivers.get(0).getRating());   // expected 1st, finished 6th: -0.05 (capped)
            assertEquals(1.31, w.drivers.get(2).getRating());   // expected 3rd, finished 4th: -0.01
            assertEquals(1.07, w.drivers.get(5).getRating());   // expected 6th, won: +0.05
        }
        @Test void academyReserveAndProdigy(){
            TestWorld w = new TestWorld();
            Driver youngster = w.world.addDriver("Youngster", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            Driver prodigy = w.world.addDriver("Prodigy", 2000, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, true);
            w.toStep(9);
            w.world.addAcademyContract(youngster.getId(), w.o(0));
            w.signReserve(youngster.getId(), w.t(0));
            w.signFullGrid();
            afterSeason(w, 0, 1, 2, 3, 4, 5);
            w.toStep(2);
            new ProgressionEngine(new FixedDiceRoller().fractions(halves(20))).progress(w.world);
            assertEquals(1.13, youngster.getRating());   // age 18: +0.10, academy +0.02, reserve +0.01
            assertEquals(1.09, prodigy.getRating());     // age 26 as a prodigy: 0.06 x 1.5
        }
        // 2.0: aerodynamics, chassis and reliability each drift; the rating and track strengths follow
        @Test void carPartsDrift(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            afterSeason(w, 0, 1, 2, 3, 4, 5);
            double[] fractions = halves(18);
            fractions[6] = 1.0 - 1e-12;   // team 0's aerodynamics gain the most they can
            w.toStep(2);
            FixedDiceRoller dice = new FixedDiceRoller().fractions(fractions);
            new ProgressionEngine(dice).progress(w.world);
            assertTrue(dice.isUsedUp());
            double range = CarRules.defaults().partRange(0.20);
            Team team = w.teams.get(0);
            assertEquals(1.5 + range, team.getCarParts().aerodynamics(), 0.001);
            assertEquals(1.5, team.getCarParts().chassis());
            assertEquals(1.5 + 0.35 * range, team.getRating(), 0.006);
            assertEquals(0.25 * range, team.getTrackAdjustments().getAdjustment(TrackType.OVAL), 0.006);
            assertEquals(TestWorld.NEUTRAL, w.teams.get(1).getTrackAdjustments());
        }
        @Test void onlyInTheOffseason(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> new ProgressionEngine(new RandomDiceRoller()).progress(w.world));
            assertThrows(IllegalStateException.class, () -> new ProgressionEngine(new RandomDiceRoller()).retire(w.world));
        }
    }

    @Nested class Retirements {
        @Test void byAgeSeatAndContract(){
            TestWorld w = new TestWorld();
            Driver veteranFreeAgent = w.world.addDriver("Veteran", 1990, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);   // 36, unsigned: 0.65
            Driver ancient = w.world.addDriver("Ancient", 1980, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);            // 46: forced
            Driver signedVeteran = w.world.addDriver("Signed", 1993, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);       // 33, raced, signed: 0.025
            for(int i = 0; i < 5; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.world.addSeatContract(signedVeteran.getId(), w.t(2), ContractType.RACE, YEAR + 1, TestWorld.salaries(2, TestWorld.MIN_SALARY), false, false, Optional.empty());
            afterSeason(w, 0, 1, 2, 3, 4, signedVeteran.getId());
            // Rolls only for drivers with a chance: driver 5 (26, unsigned, 0.15), the veteran (0.65) and the signed veteran (0.025)
            FixedDiceRoller dice = new FixedDiceRoller().fractions(0.5, 0.6, 0.03);
            w.toStep(3);
            new ProgressionEngine(dice).retire(w.world);
            assertTrue(dice.isUsedUp());
            assertEquals(DriverStatus.FREE_AGENT, w.drivers.get(5).getStatus());
            assertEquals(DriverStatus.RETIRED, veteranFreeAgent.getStatus());
            assertEquals(DriverStatus.RETIRED, ancient.getStatus());
            assertEquals(DriverStatus.ACTIVE, signedVeteran.getStatus());
            assertEquals(YEAR, veteranFreeAgent.getRetiredSeason());
        }
    }

    // Several seasons in a row: progression, retirement, a simple fill-the-seats
    // signing pass with new drivers when needed, then the next season
    @Nested class ManySeasons {
        @Test void tenSeasons(){
            for(long seed = 0; seed < 5; seed++){
                TestWorld w = new TestWorld();
                w.defaultRaces = 4;
                Random random = new Random(seed);
                RandomDiceRoller dice = new RandomDiceRoller(new Random(seed));
                w.signFullGrid();
                w.start(4);
                for(int season = 0; season < 10; season++){
                    new SeasonRunner(dice).finishSeason(w.world);
                    ProgressionEngine engine = new ProgressionEngine(dice);
                    w.toStep(2);
                    engine.progress(w.world);
                    w.toStep(3);
                    engine.retire(w.world);
                    int next = w.world.upcomingYear();
                    int needed = 0;
                    for(Team team : w.world.activeTeamsIn(w.formula.getId()))
                        needed += w.formula.getCarsPerTeam() - w.world.raceDriversOf(team.getId(), next, 1).size();
                    long free = w.world.drivers().stream().filter(d -> d.getStatus() != DriverStatus.RETIRED && w.world.raceContractOf(d.getId(), next, 1).isEmpty()).count();
                    w.toStep(8);
                    for(long i = free; i < needed; i++)
                        w.world.addDriver("Rookie", next - 19, Nationality.GBR, Gender.MALE, 0.8 + random.nextInt(5) / 10.0, TestWorld.NEUTRAL, random.nextInt(10) == 0);
                    w.toStep(10);
                    for(Team team : w.world.activeTeamsIn(w.formula.getId())){
                        int open = w.formula.getCarsPerTeam() - w.world.raceDriversOf(team.getId(), next, 1).size();
                        for(int i = 0; i < open; i++){
                            Driver driver = w.world.drivers().stream()
                                .filter(d -> d.getStatus() != DriverStatus.RETIRED && w.world.raceContractOf(d.getId(), next, 1).isEmpty())
                                .filter(d -> w.world.absenceCovering(d.getId(), next, 1).isEmpty()).findFirst().get();   // not an injured free agent
                            int seasons = 1 + random.nextInt(2);
                            w.world.addSeatContract(driver.getId(), team.getId(), ContractType.RACE, next + seasons - 1, TestWorld.salaries(seasons, TestWorld.MIN_SALARY), false, false, Optional.empty());
                        }
                    }
                    w.start(4);
                }
                assertEquals(YEAR + 10, w.world.currentSeason().get().getYear());
                assertTrue(w.world.drivers().stream().allMatch(d -> d.getRating() >= 0.5 && d.getRating() <= 2.5));
            }
        }
        @Test void youngDriversImproveOnAverage(){
            double total = 0;
            int count = 0;
            for(long seed = 0; seed < 50; seed++){
                TestWorld w = new TestWorld();
                List<Driver> young = new ArrayList<>();
                for(int i = 0; i < 4; i++)
                    young.add(w.world.addDriver("Young " + i, 2007, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
                w.signFullGrid();
                afterSeason(w, 0, 1, 2, 3, 4, 5);
                w.toStep(2);
                new ProgressionEngine(new RandomDiceRoller(new Random(seed))).progress(w.world);
                for(Driver driver : young){
                    total += driver.getRating() - 1.0;
                    count++;
                }
            }
            double average = total / count;
            assertTrue(average > 0.08 && average < 0.12, "average gain " + average);   // age 19: +0.10 plus noise
        }
    }
}
