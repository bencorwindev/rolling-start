package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.ContractEngine;
import io.rollingstart.engine.ProgressionEngine;
import io.rollingstart.engine.RookieGenerator;
import io.rollingstart.engine.NameGenerator;
import io.rollingstart.engine.SeasonRunner;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class ContractEngineTest {
    private static Rules withCareer(CareerRules career){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), career, d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame());
    }

    private static SeatContract sign(TestWorld w, long driverId, long teamId, int seasons, boolean releaseClause){
        return w.world.addSeatContract(driverId, teamId, ContractType.RACE, YEAR + seasons - 1, TestWorld.salaries(seasons, w.world.minimumSalary(teamId)), false, releaseClause, Optional.empty());
    }

    // One race finished in the given order, then the season closes
    private static TestWorld season(TestWorld w, long... order){
        w.start(1);
        w.runRound(order);
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        return w;
    }

    @Nested class Endings {
        @Test void barredChampionsLoseBarredSeats(){
            TestWorld w = new TestWorld();
            w.addJunior();
            w.signFullGrid();
            for(int i = 0; i < 6; i++)
                sign(w, w.d(6 + i), w.t(3 + i / 2), 2, false);
            w.start(1);
            w.runRound(Map.of(w.teams.get(3).getSeriesId(), new long[]{w.d(6), w.d(7), w.d(8), w.d(9), w.d(10), w.d(11)}));
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(6);
            FixedDiceRoller dice = new FixedDiceRoller();
            new ContractEngine(dice).endContracts(w.world);
            assertEquals(ContractEndReason.BARRED_CHAMPION, w.world.contractsOfDriver(w.d(6)).get(0).getEndReason().get());
            assertFalse(w.world.contractsOfDriver(w.d(7)).get(0).isTerminated());
        }
        @Test void academyAgeLimit(){
            TestWorld w = new TestWorld(withCareer(new CareerRules(1, 4, 1, 2, 23, 24, 2, 2, 3, 2, 23, 10, 0.10)));
            Driver older = w.world.addDriver("Older", 2003, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);   // 23 now, 24 next season
            AcademyContract place = w.world.addAcademyContract(older.getId(), w.o(0));
            w.signFullGrid();
            season(w, 0, 1, 2, 3, 4, 5);
            w.toStep(6);
            new ContractEngine(new FixedDiceRoller()).endContracts(w.world);
            assertEquals(AcademyExitReason.AGE_LIMIT, place.getExitReason().get());
        }
        @Test void academyNoSeat(){
            TestWorld w = new TestWorld(withCareer(new CareerRules(1, 4, 1, 2, 23, 26, 2, 2, 3, 1, 23, 10, 0.10)));
            Driver waiting = w.world.addDriver("Waiting", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            AcademyContract place = w.world.addAcademyContract(waiting.getId(), w.o(0));
            w.signFullGrid();
            season(w, 0, 1, 2, 3, 4, 5);
            w.toStep(6);
            new ContractEngine(new FixedDiceRoller()).endContracts(w.world);
            assertEquals(AcademyExitReason.NO_SEAT, place.getExitReason().get());
        }
        // Drop chance after 1 bad season, certain after 2. The prospect (2.0 + team 1.3) is expected 1st and finishes 6th.
        private AcademyContract dropCandidate(TestWorld w){
            Driver prospect = w.world.addDriver("Prospect", 2008, Nationality.GBR, Gender.MALE, 2.0, TestWorld.NEUTRAL, false);
            AcademyContract place = w.world.addAcademyContract(prospect.getId(), w.o(0));
            for(int i = 0; i < 5; i++)
                sign(w, w.d(i), w.t(i / 2), 1, false);
            sign(w, prospect.getId(), w.t(2), 1, false);
            season(w, 0, 1, 2, 3, 4, prospect.getId());
            w.toStep(6);
            return place;
        }
        @Test void academyDropIsAChance(){
            Rules rules = withCareer(new CareerRules(1, 4, 1, 2, 23, 26, 2, 1, 2, 2, 23, 10, 0.10));
            TestWorld dropped = new TestWorld(rules);
            AcademyContract place = dropCandidate(dropped);
            new ContractEngine(new FixedDiceRoller().fractions(0.4)).endContracts(dropped.world);
            assertEquals(AcademyExitReason.DROPPED, place.getExitReason().get());
            TestWorld kept = new TestWorld(rules);
            AcademyContract stays = dropCandidate(kept);
            new ContractEngine(new FixedDiceRoller().fractions(0.6)).endContracts(kept.world);
            assertFalse(stays.hasExited());
        }
        private SeatContract clauseCandidate(TestWorld w){
            SeatContract clause = sign(w, w.d(0), w.t(0), 2, true);
            for(int i = 1; i < 6; i++)
                sign(w, w.d(i), w.t(i / 2), 1, false);
            season(w, 5, 4, 3, 2, 1, 0);   // driver 0, expected 1st, finishes 6th
            w.toStep(6);
            return clause;
        }
        @Test void releaseClauseIsUsedHalfTheTime(){
            TestWorld used = new TestWorld();
            SeatContract clause = clauseCandidate(used);
            new ContractEngine(new FixedDiceRoller().fractions(0.4)).endContracts(used.world);
            assertEquals(ContractEndReason.RELEASE_CLAUSE, clause.getEndReason().get());
            TestWorld unused = new TestWorld();
            SeatContract kept = clauseCandidate(unused);
            new ContractEngine(new FixedDiceRoller().fractions(0.6)).endContracts(unused.world);
            assertFalse(kept.isTerminated());
        }
        @Test void onlyInStepSix(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            season(w, 0, 1, 2, 3, 4, 5);
            Exception e = assertThrows(IllegalStateException.class, () -> new ContractEngine(new FixedDiceRoller()).endContracts(w.world));
            assertEquals("This runs in offseason step 6; the offseason is at step 1", e.getMessage());
        }
    }

    @Nested class ReSigning {
        // Only driver `expiring` has a one-season contract; everyone else is signed for two
        private TestWorld oneExpiring(int expiring, long... order){
            TestWorld w = new TestWorld();
            for(int i = 0; i < 6; i++)
                sign(w, w.d(i), w.t(i / 2), i == expiring ? 1 : 2, false);
            season(w, order);
            w.toStep(7);
            return w;
        }
        @Test void teamKeepsAndDriverAccepts(){
            // Driver 1: 0.60 base + 0.10 (rated above the 1.25 average) = 0.70 to keep; 0.10 to refuse.
            // Length at 27: 2-3 seasons; potential 0.04, no bonus. Clause: 0.1 behind driver 0, so 20%.
            TestWorld w = oneExpiring(1, 0, 1, 2, 3, 4, 5);
            FixedDiceRoller dice = new FixedDiceRoller().fractions(0.65, 0.5, 0.1).rolls(1);
            List<SeatContract> signed = new ContractEngine(dice).reSign(w.world);
            assertTrue(dice.isUsedUp());
            SeatContract contract = signed.get(0);
            assertEquals(w.d(1), contract.getDriverId());
            assertEquals(w.t(0), contract.getTeamId());
            assertEquals(YEAR + 1, contract.getStartSeason());
            assertEquals(YEAR + 2, contract.getEndSeason());
            assertEquals(List.of(462_400L, 462_400L), contract.getSalaries());   // the ask: (1 + 3.2 x 0.4 + 0.8 x 0.04) x $200k
            assertTrue(contract.hasReleaseClause());
        }
        @Test void teamLetsDriverGo(){
            TestWorld w = oneExpiring(1, 0, 1, 2, 3, 4, 5);
            assertEquals(List.of(), new ContractEngine(new FixedDiceRoller().fractions(0.9)).reSign(w.world));   // 0.78 + 0.10
            assertTrue(w.world.raceContractOf(w.d(1), YEAR + 1, 1).isEmpty());
        }
        @Test void driverRefuses(){
            TestWorld w = oneExpiring(1, 0, 1, 2, 3, 4, 5);
            assertEquals(List.of(), new ContractEngine(new FixedDiceRoller().fractions(0.65, 0.05)).reSign(w.world));
        }
        // 1.3.1: driver 0 (1.5, above the 1.25 average) at team 2 (1.3, 0.2 behind team 0's 1.5):
        // 0.10 base + 0.5 x 0.2/0.5 = 0.30 to refuse
        private TestWorld starAtTheSlowestTeam(){
            TestWorld w = new TestWorld();
            sign(w, w.d(0), w.t(2), 1, false);
            sign(w, w.d(1), w.t(0), 2, false);
            sign(w, w.d(2), w.t(0), 2, false);
            sign(w, w.d(3), w.t(1), 2, false);
            sign(w, w.d(4), w.t(1), 2, false);
            sign(w, w.d(5), w.t(2), 2, false);
            season(w, 0, 1, 2, 3, 4, 5);
            w.toStep(7);
            return w;
        }
        @Test void aStarLeavesASlowCar(){
            assertEquals(List.of(), new ContractEngine(new FixedDiceRoller().fractions(0.5, 0.25)).reSign(starAtTheSlowestTeam().world));
            assertEquals(1, new ContractEngine(new FixedDiceRoller().fractions(0.5, 0.35, 0.9).rolls(1)).reSign(starAtTheSlowestTeam().world).size());
        }
        @Test void poorResultsLowerTheChance(){
            // Driver 0: expected 1st, finished 6th: 0.78 - 0.30 (capped) + 0.10 = 0.58
            TestWorld kept = oneExpiring(0, 5, 4, 3, 2, 1, 0);
            assertEquals(1, new ContractEngine(new FixedDiceRoller().fractions(0.35, 0.5, 0.9).rolls(1)).reSign(kept.world).size());
            TestWorld released = oneExpiring(0, 5, 4, 3, 2, 1, 0);
            assertEquals(0, new ContractEngine(new FixedDiceRoller().fractions(0.6)).reSign(released.world).size());
        }
        @Test void veteransAreRarelyKept(){
            TestWorld w = new TestWorld();
            Driver veteran = w.world.addDriver("Veteran", 1985, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);   // 41: clamped to 5%
            for(int i = 0; i < 5; i++)
                sign(w, w.d(i), w.t(i / 2), 2, false);
            sign(w, veteran.getId(), w.t(2), 1, false);
            season(w, 0, 1, 2, 3, 4, veteran.getId());
            w.toStep(7);
            assertEquals(0, new ContractEngine(new FixedDiceRoller().fractions(0.06)).reSign(w.world).size());
        }
        @Test void prodigiesGetLongerDeals(){
            TestWorld w = new TestWorld();
            Driver prodigy = w.world.addDriver("Prodigy", 2006, Nationality.GBR, Gender.MALE, 1.4, TestWorld.NEUTRAL, true);   // 21 next season
            for(int i = 0; i < 5; i++)
                sign(w, w.d(i), w.t(i / 2), 2, false);
            sign(w, prodigy.getId(), w.t(2), 1, false);
            season(w, 0, 1, 2, 3, 4, prodigy.getId());
            w.toStep(7);
            // Up to 22: 1-2 seasons, rolled 2, plus 1 for potential
            SeatContract contract = new ContractEngine(new FixedDiceRoller().fractions(0.1, 0.5, 0.9).rolls(2)).reSign(w.world).get(0);
            assertEquals(3, contract.lengthInSeasons());
        }
        @Test void reservesAreRenewedForOneSeason(){
            TestWorld w = new TestWorld();
            Driver reserve = w.world.addDriver("Reserve", 1998, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            for(int i = 0; i < 6; i++)
                sign(w, w.d(i), w.t(i / 2), 2, false);
            w.signReserve(reserve.getId(), w.t(0));
            season(w, 0, 1, 2, 3, 4, 5);
            w.toStep(7);
            // 0.75 base - 0.10 (rated below average) = 0.65; refusal 0.10
            SeatContract contract = new ContractEngine(new FixedDiceRoller().fractions(0.6, 0.5)).reSign(w.world).get(0);
            assertEquals(ContractType.RESERVE, contract.getType());
            assertEquals(1, contract.lengthInSeasons());
            assertEquals(TestWorld.MIN_RESERVE_SALARY, contract.salaryFor(YEAR + 1));
        }
        @Test void onlyInStepSeven(){
            TestWorld w = oneExpiring(1, 0, 1, 2, 3, 4, 5);
            w.toStep(8);
            assertThrows(IllegalStateException.class, () -> new ContractEngine(new FixedDiceRoller()).reSign(w.world));
        }
    }

    // Several full seasons through every engine built so far, with a simple seat-filling
    // pass standing in for the market
    @Nested class ManySeasons {
        @Test void fiveSeasonsThroughTheEngines(){
            for(long seed = 0; seed < 5; seed++){
                TestWorld w = new TestWorld();
                w.defaultRaces = 3;
                RandomDiceRoller dice = new RandomDiceRoller(new Random(seed));
                NameGenerator names = new NameGenerator();
                w.signFullGrid();
                w.start(3);
                for(int year = 0; year < 5; year++){
                    new SeasonRunner(dice).finishSeason(w.world);
                    w.toStep(2);
                    new ProgressionEngine(dice).progress(w.world);
                    w.toStep(3);
                    new ProgressionEngine(dice).retire(w.world);
                    w.toStep(6);
                    new ContractEngine(dice).endContracts(w.world);
                    w.toStep(7);
                    new ContractEngine(dice).reSign(w.world);
                    w.toStep(8);
                    new RookieGenerator(dice, names).generate(w.world);
                    w.toStep(10);
                    int next = w.world.upcomingYear();
                    for(Team team : w.world.activeTeamsIn(w.formula.getId()))
                        while(w.world.raceDriversOf(team.getId(), next, 1).size() < w.formula.getCarsPerTeam()){
                            Driver free = w.world.drivers().stream().filter(d -> d.getStatus() != DriverStatus.RETIRED
                                && w.world.raceContractOf(d.getId(), next, 1).isEmpty() && w.world.absenceCovering(d.getId(), next, 1).isEmpty()).findFirst().get();
                            w.signRace(free.getId(), team.getId(), 1);
                        }
                    w.start(3);
                }
                assertEquals(YEAR + 5, w.world.currentSeason().get().getYear());
            }
        }
    }
}
