package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.MidSeasonEngine;
import io.rollingstart.engine.SeasonRunner;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class MidSeasonEngineTest {
    private static Rules withInjuries(InjuryRules injuries){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), injuries, d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(), d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame());
    }
    private static final Rules NO_INJURIES = withInjuries(new InjuryRules(0, 0, 0, 0));

    private static List<OptionalLong> lineup(World world, long teamId){
        int year = world.currentSeason().get().getYear();
        return world.lineupOf(teamId, year, world.completedRounds() + 1).get().getSeats();
    }
    private static List<OptionalLong> seats(Long... drivers){
        return java.util.Arrays.stream(drivers).map(d -> d == null ? OptionalLong.empty() : OptionalLong.of(d)).toList();
    }
    private static Driver addDriver(TestWorld w, String name, int born, double rating){
        Driver driver = w.world.addDriver(name, born, Nationality.GBR, Gender.MALE, rating, TestWorld.NEUTRAL, false);
        w.drivers.add(driver);
        return driver;
    }
    private static void injure(TestWorld w, long driverId, OptionalLong teamId){
        w.world.addAbsence(driverId, teamId, YEAR, 1, AbsenceReason.INJURY);
    }
    private static void prepare(TestWorld w){
        new MidSeasonEngine(new RandomDiceRoller(new Random(1))).prepareRound(w.world);
    }

    @Nested class Injuries {
        // Rolls go in driver ID order: an injury chance, then (if no injury) an illness chance,
        // then continue chances for the length. 0.9 never triggers; 0.001 always does.
        @Test void injuryRolledAndRecorded(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(3);
            FixedDiceRoller dice = new FixedDiceRoller().fractions(0.001, 0.1, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9);
            new MidSeasonEngine(dice).prepareRound(w.world);
            assertTrue(dice.isUsedUp());
            Absence absence = w.world.absenceCovering(w.d(0), YEAR, 1).get();
            assertEquals(AbsenceReason.INJURY, absence.getReason());
            assertEquals(OptionalLong.of(w.t(0)), absence.getTeamId());
            assertEquals(2, absence.getEndRound());                     // one continue: two rounds
            assertEquals(seats(null, w.d(1)), lineup(w.world, w.t(0)));  // nobody to stand in
        }
        @Test void illnessForAFreeAgentHasNoTeam(){
            TestWorld w = new TestWorld();
            for(int i = 0; i < 5; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.start(1);
            double[] fractions = new double[13];
            java.util.Arrays.fill(fractions, 0.9);
            fractions[10] = 0.9;     // driver 5: no injury
            fractions[11] = 0.001;   // driver 5: illness
            fractions[12] = 0.9;     // over after one round
            FixedDiceRoller dice = new FixedDiceRoller().fractions(fractions);
            new MidSeasonEngine(dice).prepareRound(w.world);
            Absence absence = w.world.absenceCovering(w.d(5), YEAR, 1).get();
            assertEquals(AbsenceReason.ILLNESS, absence.getReason());
            assertTrue(absence.getTeamId().isEmpty());
        }
        @Test void longInjuriesCarryIntoNextSeason(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(2);
            double[] fractions = new double[14];
            java.util.Arrays.fill(fractions, 0.9);
            fractions[0] = 0.001;    // driver 0 injured
            fractions[1] = 0.1;      // continues
            fractions[2] = 0.1;      // continues: three rounds in all
            FixedDiceRoller dice = new FixedDiceRoller().fractions(fractions);
            new MidSeasonEngine(dice).prepareRound(w.world);
            Absence absence = w.world.absenceCovering(w.d(0), YEAR, 1).get();
            assertEquals(YEAR + 1, absence.getEndSeason());
            assertEquals(1, absence.getEndRound());
            assertTrue(absence.carriesOver());
        }
        @Test void alreadyAbsentDriversAreNotRolled(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            injure(w, w.d(0), OptionalLong.of(w.t(0)));
            FixedDiceRoller dice = new FixedDiceRoller().fractions(0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9, 0.9);
            new MidSeasonEngine(dice).prepareRound(w.world);
            assertTrue(dice.isUsedUp());   // five drivers, two rolls each
        }
    }

    @Nested class StandIns {
        @Test void contractedDriversRace(){
            TestWorld w = new TestWorld(NO_INJURIES);
            w.signFullGrid();
            w.start(1);
            prepare(w);
            assertEquals(seats(w.d(0), w.d(1)), lineup(w.world, w.t(0)));
            assertEquals(seats(w.d(4), w.d(5)), lineup(w.world, w.t(2)));
        }
        @Test void reserveBeforeAcademyAndBestReserveFirst(){
            TestWorld w = new TestWorld(NO_INJURIES);
            w.signFullGrid();
            Driver weakReserve = addDriver(w, "Weak reserve", 1995, 1.0);
            Driver strongReserve = addDriver(w, "Strong reserve", 1995, 1.3);
            Driver prospect = addDriver(w, "Prospect", 2008, 2.0);
            w.signReserve(weakReserve.getId(), w.t(0));
            w.signReserve(strongReserve.getId(), w.t(0));
            w.toStep(9);
            w.world.addAcademyContract(prospect.getId(), w.o(0));
            w.start(1);
            injure(w, w.d(0), OptionalLong.of(w.t(0)));
            prepare(w);
            assertEquals(seats(strongReserve.getId(), w.d(1)), lineup(w.world, w.t(0)));
        }
        @Test void bestAcademyDriverWhenNoReserves(){
            TestWorld w = new TestWorld(NO_INJURIES);
            w.signFullGrid();
            addDriver(w, "Junior A", 2008, 1.0);
            Driver better = addDriver(w, "Junior B", 2008, 1.4);
            w.toStep(9);
            w.world.addAcademyContract(w.d(6), w.o(1));
            w.toStep(9);
            w.world.addAcademyContract(better.getId(), w.o(1));
            w.start(1);
            injure(w, w.d(2), OptionalLong.of(w.t(1)));
            injure(w, w.d(3), OptionalLong.of(w.t(1)));
            prepare(w);
            assertEquals(seats(better.getId(), w.d(6)), lineup(w.world, w.t(1)));
        }
        // Driver 2 races for team 1 and is team 0's reserve; driver 0 is injured. Team 0
        // calls up driver 2, and team 1 calls up its organization's academy driver.
        @Test void callUpChain(){
            TestWorld w = TestWorld.sharedOrganization(NO_INJURIES);
            w.signFullGrid();
            w.signReserve(w.d(2), w.t(0));
            Driver junior = addDriver(w, "Junior", 2008, 1.0);
            w.toStep(9);
            w.world.addAcademyContract(junior.getId(), w.o(0));   // team 1's organization
            w.start(1);
            injure(w, w.d(0), OptionalLong.of(w.t(0)));
            prepare(w);
            assertEquals(seats(w.d(2), w.d(1)), lineup(w.world, w.t(0)));
            assertEquals(seats(junior.getId(), w.d(3)), lineup(w.world, w.t(1)));
            Absence callUp = w.world.absenceCovering(w.d(2), YEAR, 1).get();
            assertEquals(AbsenceReason.CALL_UP, callUp.getReason());
            assertEquals(OptionalLong.of(w.t(1)), callUp.getTeamId());
        }
        // Team 1 calls up its reserve, driver 0, from team 0, after team 0's reserve turn
        // has gone by; team 0 must still use its own reserve before its academy driver
        @Test void aSeatOpenedByACallUpGoesToAReserveFirst(){
            TestWorld w = TestWorld.sharedOrganization(NO_INJURIES);
            w.signFullGrid();
            w.signReserve(w.d(0), w.t(1));
            Driver reserve = addDriver(w, "Reserve", 2000, 0.8);
            w.signReserve(reserve.getId(), w.t(0));
            Driver academy = addDriver(w, "Academy", 2008, 1.4);
            w.world.addAcademyContract(academy.getId(), w.o(0));
            w.start(1);
            injure(w, w.d(2), OptionalLong.of(w.t(1)));
            prepare(w);
            assertEquals(seats(w.d(0), w.d(3)), lineup(w.world, w.t(1)));
            assertEquals(seats(reserve.getId(), w.d(1)), lineup(w.world, w.t(0)));
        }
        // Team 0 (no reserves) calls up its academy driver from team 1 in the academy pass;
        // team 1, later in that pass, must wait for its own reserve, not take an academy driver
        @Test void aSeatOpenedInTheAcademyPassGoesToAReserve(){
            TestWorld w = TestWorld.sharedOrganization(NO_INJURIES);
            Driver crossover = addDriver(w, "Crossover", 2008, 1.0);
            w.world.addAcademyContract(crossover.getId(), w.o(0));
            Driver teamOneAcademy = addDriver(w, "Academy", 2008, 1.4);
            w.world.addAcademyContract(teamOneAcademy.getId(), w.o(1));
            Driver reserve = addDriver(w, "Reserve", 2000, 0.8);
            w.signRace(w.d(0), w.t(0), 1);
            w.signRace(w.d(1), w.t(0), 1);
            w.signRace(crossover.getId(), w.t(1), 1);
            w.signRace(w.d(3), w.t(1), 1);
            w.signRace(w.d(4), w.t(2), 1);
            w.signRace(w.d(5), w.t(2), 1);
            w.signReserve(reserve.getId(), w.t(1));
            w.start(1);
            injure(w, w.d(0), OptionalLong.of(w.t(0)));
            prepare(w);
            assertEquals(seats(crossover.getId(), w.d(1)), lineup(w.world, w.t(0)));
            assertEquals(seats(reserve.getId(), w.d(3)), lineup(w.world, w.t(1)));
        }
        // The same free agent is team 0's reserve and in organization 1's academy;
        // both teams need someone. The reserve claim wins.
        @Test void reserveClaimBeatsAcademyClaim(){
            TestWorld w = new TestWorld(NO_INJURIES);
            w.signFullGrid();
            Driver shared = addDriver(w, "Shared", 2008, 1.0);
            w.signReserve(shared.getId(), w.t(0));
            w.toStep(9);
            w.world.addAcademyContract(shared.getId(), w.o(1));
            w.start(1);
            injure(w, w.d(0), OptionalLong.of(w.t(0)));
            injure(w, w.d(2), OptionalLong.of(w.t(1)));
            prepare(w);
            assertEquals(seats(shared.getId(), w.d(1)), lineup(w.world, w.t(0)));
            assertEquals(seats(null, w.d(3)), lineup(w.world, w.t(1)));
        }
        // Organization 0 owns a Formula team and a Junior team, both a driver short;
        // its one academy driver goes to the higher tier
        @Test void higherTierClaimsAcademyDriverFirst(){
            TestWorld w = new TestWorld(NO_INJURIES);
            w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            Driver prospect = addDriver(w, "Prospect", 2008, 1.0);
            w.toStep(9);
            w.world.addAcademyContract(prospect.getId(), w.o(0));
            w.start(1);
            injure(w, w.d(0), OptionalLong.of(w.t(0)));
            injure(w, w.d(6), OptionalLong.of(w.t(3)));
            prepare(w);
            assertEquals(seats(prospect.getId(), w.d(1)), lineup(w.world, w.t(0)));
            assertEquals(seats(null, w.d(7)), lineup(w.world, w.t(3)));
        }
        @Test void equallyRatedReservesAreDrawn(){
            TestWorld w = new TestWorld(NO_INJURIES);
            w.signFullGrid();
            Driver first = addDriver(w, "First", 1995, 1.0);
            Driver second = addDriver(w, "Second", 1995, 1.0);
            w.signReserve(first.getId(), w.t(0));
            w.signReserve(second.getId(), w.t(0));
            w.start(1);
            injure(w, w.d(0), OptionalLong.of(w.t(0)));
            new MidSeasonEngine(new FixedDiceRoller().rolls(2)).prepareRound(w.world);
            assertEquals(seats(second.getId(), w.d(1)), lineup(w.world, w.t(0)));
        }
        @Test void onlyDuringASeason(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> prepare(w));
        }
    }

    @Nested class WholeSeasons {
        @Test void runnerPlaysASeasonToTheEnd(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(4);
            Season season = new SeasonRunner(new RandomDiceRoller(new Random(7))).finishSeason(w.world);
            assertTrue(season.isClosed());
            assertEquals(4, w.world.raceResults().size());
            assertEquals(World.Phase.OFFSEASON, w.world.phase());
        }
        // Two series, reserves racing elsewhere and academies everywhere, with injuries
        // far more common than normal: every round must still pass World's checks
        @Test void manySeasonsWithHeavyInjuries(){
            for(long seed = 0; seed < 40; seed++){
                TestWorld w = new TestWorld(withInjuries(new InjuryRules(0.15, 0.15, 0.5, 0.2)));
                Series junior = w.addJunior();
                w.signFullGrid();
                w.signJuniorGrid();
                w.signReserve(w.d(6), w.t(0));    // junior drivers as Formula reserves
                w.signReserve(w.d(8), w.t(1));
                w.signReserve(w.d(9), w.t(1));
                for(int i = 0; i < 4; i++){
                    Driver prospect = addDriver(w, "Prospect " + i, 2008, 1.0 + i * 0.1);
                    w.toStep(9);
                    w.world.addAcademyContract(prospect.getId(), w.o(i % 3));
                }
                w.toStep(9);
                w.world.addAcademyContract(w.d(10), w.o(2));
                w.numberCars();
                w.world.startSeason(Map.of(w.formula.getId(), List.of(w.road.getId(), w.oval.getId(), w.road.getId(), w.road.getId(), w.oval.getId()),
                    junior.getId(), List.of(w.oval.getId(), w.road.getId(), w.road.getId())));
                long s = seed;
                assertDoesNotThrow(() -> new SeasonRunner(new RandomDiceRoller(new Random(s))).finishSeason(w.world), "seed " + seed);
            }
        }
        @Test void callUpsHappenInPractice(){
            int callUps = 0;
            for(long seed = 0; seed < 20; seed++){
                TestWorld w = TestWorld.sharedOrganization(withInjuries(new InjuryRules(0.15, 0.15, 0.5, 0.2)));
                w.signFullGrid();
                w.signReserve(w.d(2), w.t(0));   // teams 0 and 1 share an organization, so they may share drivers
                w.signReserve(w.d(0), w.t(1));
                w.start(5);
                new SeasonRunner(new RandomDiceRoller(new Random(seed))).finishSeason(w.world);
                callUps += (int) w.world.absences().stream().filter(a -> a.getReason() == AbsenceReason.CALL_UP).count();
            }
            assertTrue(callUps > 0, "no call-ups in 20 heavy-injury seasons");
        }
    }
}
