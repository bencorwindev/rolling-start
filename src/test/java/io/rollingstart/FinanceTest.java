package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.FinanceEngine;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class FinanceTest {
    // Basic world (threshold $500k, minimum salary $200k), one race finished 0-5:
    // team 0 (16 points) 1st, team 1 (7) 2nd, team 2 (3) 3rd. Left at step 1, unsettled.
    private static TestWorld closed(TestWorld w){
        w.start(1);
        w.runRound(0, 1, 2, 3, 4, 5);
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        return w;
    }
    private static TestWorld closed(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        return closed(w);
    }
    private static Map<Long, Long> noRandom(TestWorld w, long organization){
        return Map.of(w.world.teamsOf(organization).get(0).getId(), 0L);
    }

    @Nested class Settlement {
        @Test void championTeamsBooks(){
            TestWorld w = closed();
            OrganizationFinances record = w.world.settleSeasonFinances(w.o(0), noRandom(w, w.o(0)));
            TeamFinances team = record.teams().get(0);
            assertEquals(800_000, team.tierIncome());                   // 1.6 x threshold
            assertEquals(750_000, team.prizeMoney());                   // 1.5 x threshold for the champion
            assertEquals(77_500, team.guaranteedSponsorship());         // 5% of $1.55M
            assertEquals(0, team.payDriverSponsorship());
            assertEquals(155_000, team.resultsSponsorship());           // the full 10% for 1st
            assertEquals(400_000, team.salaries());
            assertEquals(575_000, team.runningCosts());                 // 0.65 + 0.25 x 2 cars = 1.15 x threshold
            assertEquals(807_500, record.net());
            assertEquals(10_807_500, record.closingBalance());
            assertEquals(10_807_500, w.orgs.get(0).getBalance());
        }
        @Test void runningCostsGrowWithCars(){
            EconomyRules economy = EconomyRules.defaults();
            assertEquals(450_000, economy.runningCosts(500_000, 1));
            assertEquals(575_000, economy.runningCosts(500_000, 2));
            assertEquals(825_000, economy.runningCosts(500_000, 4));
            assertEquals(825_000, economy.runningCosts(500_000, 8));    // 1.3.1: cars past the fourth add nothing
            assertEquals(825_000, economy.runningCosts(500_000, 10));
            assertThrows(IllegalArgumentException.class, () -> economy.runningCosts(500_000, 0));
        }
        @Test void oneCarCostsLessInTheBooks(){
            TestWorld w = TestWorld.sharedCars();   // one car a team, two drivers in it
            w.signFullGrid();
            w.start(1);
            w.defaultLineups();
            new io.rollingstart.engine.RaceSimulator(new RandomDiceRoller(new Random(8))).runRace(w.world, w.formula.getId());
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            assertEquals(450_000, w.world.settleSeasonFinances(w.o(0), noRandom(w, w.o(0))).teams().get(0).runningCosts());
        }
        @Test void lowerPlacesEarnLess(){
            TestWorld w = closed();
            TeamFinances second = w.world.settleSeasonFinances(w.o(1), noRandom(w, w.o(1))).teams().get(0);
            assertEquals(687_500, second.prizeMoney());                 // 0.125 less per place
            assertEquals(74_375, second.resultsSponsorship());          // half of 10% of $1,487,500
            TeamFinances last = w.world.settleSeasonFinances(w.o(2), noRandom(w, w.o(2))).teams().get(0);
            assertEquals(625_000, last.prizeMoney());
            assertEquals(0, last.resultsSponsorship());
        }
        @Test void randomSponsorshipWithinTenPercent(){
            TestWorld w = closed();
            assertEquals(155_000, w.world.maxRandomSponsorship(w.t(0), YEAR));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.settleSeasonFinances(w.o(0), Map.of(w.t(0), 155_001L)));
            assertEquals("Team 0's random sponsorship must be between 0 and $155000", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.settleSeasonFinances(w.o(0), Map.of()));
            assertEquals(155_000, w.world.settleSeasonFinances(w.o(0), Map.of(w.t(0), 155_000L)).teams().get(0).randomSponsorship());
        }
        @Test void payDriverBringsSponsorship(){
            TestWorld w = new TestWorld();
            w.world.addSeatContract(w.d(0), w.t(0), ContractType.RACE, YEAR, TestWorld.salaries(1, TestWorld.MIN_SALARY), true, false, Optional.empty());
            for(int i = 1; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            closed(w);
            assertEquals(77_500, w.world.settleSeasonFinances(w.o(0), noRandom(w, w.o(0))).teams().get(0).payDriverSponsorship());
        }
        @Test void partSeasonsPayTheirShare(){
            TestWorld w = TestWorld.strugglingDriverOne();
            w.world.terminateContract(w.world.raceContractOf(w.d(1), YEAR + 1, 3).get().getId(), ContractEndReason.DROPPED);
            w.signRace(w.d(6), w.t(0), 1);
            for(int round = 3; round <= 6; round++)
                w.runRound(0, 6, 2, 3, 4, 5);
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            // Driver 0 a full season, driver 1 two races of six, the replacement four
            assertEquals(400_000, w.world.settleSeasonFinances(w.o(0), noRandom(w, w.o(0))).teams().get(0).salaries());
        }
        @Test void academySubsidies(){
            TestWorld w = new TestWorld();
            Driver prospect = w.world.addDriver("Prospect", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            w.world.addAcademyContract(prospect.getId(), w.o(1));
            for(int i = 0; i < 5; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.world.addSeatContract(prospect.getId(), w.t(2), ContractType.RACE, YEAR, TestWorld.salaries(1, TestWorld.MIN_SALARY), false, false,
                Optional.of(new SeatContract.Subsidy(w.o(1), List.of(50_000L))));
            w.start(1);
            w.runRound(0, 1, 2, 3, 4, prospect.getId());
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            TeamFinances receiving = w.world.settleSeasonFinances(w.o(2), noRandom(w, w.o(2))).teams().get(0);
            assertEquals(400_000, receiving.salaries());
            assertEquals(50_000, receiving.subsidiesReceived());
            assertEquals(50_000, w.world.settleSeasonFinances(w.o(1), noRandom(w, w.o(1))).subsidiesPaid());
        }
        @Test void oncePerSeasonAndOnlyInStepOne(){
            TestWorld w = closed();
            w.world.settleSeasonFinances(w.o(0), noRandom(w, w.o(0)));
            assertThrows(IllegalStateException.class, () -> w.world.settleSeasonFinances(w.o(0), noRandom(w, w.o(0))));
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.advanceOffseason());
            assertEquals("Organization 1's season finances must be settled first", e.getMessage());
        }
        @Test void engineSettlesEveryone(){
            TestWorld w = closed();
            List<OrganizationFinances> records = new FinanceEngine(new FixedDiceRoller().fractions(0.5, 0.0, 0.999)).settle(w.world);
            assertEquals(3, records.size());
            assertEquals(77_500, records.get(0).teams().get(0).randomSponsorship());
            assertEquals(2, w.world.advanceOffseason());
        }
    }

    @Nested class Budgets {
        @Test void committedSalariesAndUsableBudget(){
            TestWorld w = new TestWorld();
            for(int i = 0; i < 6; i++)
                w.world.addSeatContract(w.d(i), w.t(i / 2), ContractType.RACE, YEAR + 1, TestWorld.salaries(2, TestWorld.MIN_SALARY), false, false, Optional.empty());
            closed(w);
            w.toStep(10);
            assertEquals(400_000, w.world.committedSalaries(w.o(0)));
            assertEquals(w.orgs.get(0).getBalance() - 400_000, w.world.usableBudget(w.o(0)));
        }
        @Test void spendingLimitFromStyle(){
            TestWorld w = closed();
            w.toStep(10);
            // Neutral: 90% of what the team can pay and break even, and some of its savings
            long room = w.world.payRoom(w.t(0));
            assertEquals(room * 0.9 + (w.orgs.get(0).getBalance() - 750_000) * 0.08, FinanceEngine.salariesAllowed(w.world, w.o(0)), 1);
            assertEquals(FinanceEngine.salariesAllowed(w.world, w.o(0)), FinanceEngine.spendingLimit(w.world, w.o(0)));   // nobody signed yet
            w.world.adjustBalance(w.o(0), -w.orgs.get(0).getBalance() - 1_000_000);   // in debt: open seats' minimums still allowed
            assertEquals(400_000, FinanceEngine.spendingLimit(w.world, w.o(0)));
        }
        @Test void salaryAsks(){
            TestWorld w = closed();
            w.toStep(10);
            // Driver 0: rating 1.5 (+1.6), potential at 27 0.04 (+0.032), one championship (+0.4) = 3.032 x $200k
            assertEquals(606_400, FinanceEngine.salaryAsk(w.world, w.d(0), w.t(1)));
            assertEquals(206_400, FinanceEngine.salaryAsk(w.world, w.d(5), w.t(1)));  // rating 1.0: only potential's 0.032 above the minimum
            assertEquals(6.6, FinanceRules.defaults().askMultiplier(2.0, 1.0, 10), 1e-9);
            assertEquals(8.0, FinanceRules.defaults().askMultiplier(3.0, 1.0, 10));   // capped
        }
        @Test void onePayDriverPerTeam(){
            TestWorld w = closed();
            w.toStep(10);
            FinanceEngine finance = new FinanceEngine(new FixedDiceRoller().fractions(0.05, 0.05));
            assertTrue(finance.rollPayDriver(w.world, w.t(0)));
            w.world.addSeatContract(w.d(0), w.t(0), ContractType.RACE, YEAR + 1, TestWorld.salaries(1, TestWorld.MIN_SALARY), true, false, Optional.empty());
            assertFalse(finance.rollPayDriver(w.world, w.t(0)));
        }
    }

    @Nested class CutsAndFolds {
        @Test void deepDebtCutsTheWorstTeam(){
            TestWorld w = new TestWorld();
            Team second = w.world.addStartingTeam("B Team", w.formula.getId(), w.o(0), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            w.signFullGrid();
            closed(w);
            w.underThreshold(w.o(0));
            List<Team> cut = new FinanceEngine(new FixedDiceRoller()).cutsAndFolds(w.world);
            assertEquals(List.of(second), cut);   // an empty team: no salaries but last place, the lower net
            assertTrue(w.orgs.get(0).isActive());
            assertEquals(TeamStatus.FOLDED, second.getStatus());
        }
        @Test void lastTeamFoldsTheOrganization(){
            TestWorld w = closed();
            w.underThreshold(w.o(2));
            new FinanceEngine(new FixedDiceRoller()).cutsAndFolds(w.world);
            assertFalse(w.orgs.get(2).isActive());
        }
        @Test void withinThresholdNothingHappens(){
            TestWorld w = closed();
            w.toStep(4);
            assertEquals(List.of(), new FinanceEngine(new FixedDiceRoller()).cutsAndFolds(w.world));
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.foldTeam(w.t(0)));
            assertEquals("Organization 0 is within its debt threshold, so it keeps its teams", e.getMessage());
        }
        @Test void oneCutPerOffseason(){
            TestWorld w = new TestWorld();
            w.world.addStartingTeam("B Team", w.formula.getId(), w.o(0), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            w.signFullGrid();
            closed(w);
            w.underThreshold(w.o(0));
            new FinanceEngine(new FixedDiceRoller()).cutsAndFolds(w.world);
            w.underThreshold(w.o(0));
            assertEquals(List.of(), new FinanceEngine(new FixedDiceRoller()).cutsAndFolds(w.world));
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.foldTeam(w.t(0)));
            assertEquals("Organization 0 has already cut a team this offseason", e.getMessage());
        }
    }

    @Nested class ManagementChanges {
        @Test void profitableYearsMakeChangesRare(){
            TestWorld w = closed();
            w.toStep(4);
            // Neutral, profitable: 15% - 10% = 5%. Organization 0 rolls 0.01 (changes), the others 0.5 (don't).
            // Neutral may become Questionable or Cautious; roll 1 picks Questionable.
            new FinanceEngine(new FixedDiceRoller().fractions(0.01, 0.5, 0.5).rolls(1)).managementChanges(w.world);
            assertEquals(ManagementStyle.QUESTIONABLE, w.orgs.get(0).getManagementStyle());
            assertEquals(ManagementStyle.NEUTRAL, w.orgs.get(1).getManagementStyle());
        }
        @Test void afterACutMovesLeanToNeutral(){
            TestWorld w = new TestWorld();
            Organization questionable = w.world.addOrganization("Questionable", ManagementStyle.QUESTIONABLE, 10_000_000);
            w.world.addStartingTeam("Q1", w.formula.getId(), questionable.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            Team q2 = w.world.addStartingTeam("Q2", w.formula.getId(), questionable.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            w.signFullGrid();
            closed(w);
            w.underThreshold(questionable.getId());
            w.world.foldTeam(q2.getId());
            // Organizations 0-2 roll 0.9 (no change); Questionable rolls 0.1 under 15% + 25% + 10% (one season in debt).
            // Options in style order: Reckless (1), Strategic (2, toward Neutral), Neutral (2): roll 2 of 5 lands on Strategic.
            new FinanceEngine(new FixedDiceRoller().fractions(0.9, 0.9, 0.9, 0.1).rolls(2)).managementChanges(w.world);
            assertEquals(ManagementStyle.STRATEGIC, questionable.getManagementStyle());
        }
        @Test void debtStreak(){
            TestWorld w = closed();
            w.world.adjustBalance(w.o(0), -20_000_000);   // still in debt after this season's profit
            w.toStep(2);
            assertEquals(1, FinanceEngine.debtStreak(w.world, w.o(0)));
            assertEquals(0, FinanceEngine.debtStreak(w.world, w.o(1)));
        }
    }
}
