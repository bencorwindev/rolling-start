package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.ContractEngine;
import io.rollingstart.engine.FinanceEngine;
import io.rollingstart.engine.MarketEngine;
import io.rollingstart.engine.ProgressionEngine;
import io.rollingstart.engine.RookieGenerator;
import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.TeamGenerator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class MarketTest {
    private static SeatContract sign(TestWorld w, long driverId, long teamId, int seasons){
        int start = w.world.phase() == World.Phase.IN_SEASON ? w.world.currentSeason().get().getYear() : w.world.upcomingYear();
        return w.world.addSeatContract(driverId, teamId, ContractType.RACE, start + seasons - 1, TestWorld.salaries(seasons, w.world.minimumSalary(teamId)), false, false, Optional.empty());
    }
    private static TestWorld closed(TestWorld w){
        w.start(1);
        w.runRound();
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        return w;
    }
    private static void allSeatsFilled(World world){
        for(Team team : world.teams())
            if(team.getStatus() == TeamStatus.ACTIVE)
                assertEquals(0, world.openRaceSeats(team.getId()), "team " + team.getId());
    }

    @Nested class RaceMarket {
        @Test void fillsEverySeat(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            closed(w);
            w.toStep(9);   // rookies arrive in step 8 if needed
            w.toStep(10);
            List<SeatContract> signed = new MarketEngine(new RandomDiceRoller(new Random(2))).raceMarket(w.world);
            assertEquals(6, signed.size());
            allSeatsFilled(w.world);
            assertEquals(6, signed.stream().map(SeatContract::getDriverId).distinct().count());
            assertDoesNotThrow(() -> w.world.advanceOffseason());
        }
        @Test void openSeatsBlockTheNextStep(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            closed(w);
            w.toStep(10);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.advanceOffseason());
            assertEquals("Team 0 still has an open race seat; every seat must be filled in the market", e.getMessage());
        }
        @Test void offersAreTheAskWhenAffordable(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            closed(w);
            w.toStep(10);
            for(SeatContract contract : new MarketEngine(new RandomDiceRoller(new Random(3))).raceMarket(w.world))
                assertEquals(FinanceEngine.salaryAsk(w.world, contract.getDriverId(), contract.getTeamId()), contract.salaryFor(YEAR + 1),
                    "driver " + contract.getDriverId());
        }
        @Test void brokeOrganizationsPayTheMinimum(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            closed(w);
            w.toStep(4);
            for(int i = 0; i < 3; i++)
                w.world.adjustBalance(w.o(i), -w.orgs.get(i).getBalance() - 1);   // just in debt, still within the threshold
            w.toStep(10);
            for(SeatContract contract : new MarketEngine(new RandomDiceRoller(new Random(4))).raceMarket(w.world))
                assertEquals(TestWorld.MIN_SALARY, contract.salaryFor(YEAR + 1));
        }
        @Test void lowerTierDriversMoveUp(){
            // Formula seats are open (one-season deals); Junior drivers are signed for two seasons
            TestWorld w = new TestWorld();
            w.addJunior();
            w.signFullGrid();
            for(int i = 0; i < 6; i++)
                sign(w, w.d(6 + i), w.t(3 + i / 2), 2);
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(2);
            for(int i = 0; i < 6; i++)
                w.world.changeDriverRating(w.d(6 + i), 2.0);   // Junior drivers now clearly the best available
            w.toStep(3);
            for(int i = 0; i < 6; i++)
                w.world.retireDriver(w.d(i));   // no Formula free agents left
            w.toStep(10);
            new MarketEngine(new RandomDiceRoller(new Random(5))).raceMarket(w.world);
            allSeatsFilled(w.world);
            long movers = w.world.seatContracts().stream().filter(c -> c.getEndReason().orElse(null) == ContractEndReason.PROMOTED).count();
            assertTrue(movers > 0, "no Junior driver moved up");
            for(SeatContract left : w.world.seatContracts())
                if(left.getEndReason().orElse(null) == ContractEndReason.PROMOTED){
                    SeatContract joined = w.world.raceContractOf(left.getDriverId(), YEAR + 1, 1).get();
                    assertTrue(w.world.series(w.world.team(joined.getTeamId()).getSeriesId()).getTier() < 2);
                }
        }
        // The only open seat is at broke team 0; the prospect is in Org 1's academy, so Org 1 pays the gap to their ask
        @Test void academyDriversAtOutsideTeamsGetSubsidies(){
            TestWorld w = new TestWorld();
            Driver prospect = w.world.addDriver("Prospect", 2008, Nationality.GBR, Gender.MALE, 2.5, TestWorld.NEUTRAL, true);
            w.world.addAcademyContract(prospect.getId(), w.o(1));
            w.signFullGrid();
            closed(w);
            w.toStep(4);
            w.world.adjustBalance(w.o(0), -w.orgs.get(0).getBalance() - 1);   // team 0 can only pay minimums
            w.toStep(7);
            for(int i : new int[]{0, 2, 3, 4, 5})
                sign(w, w.d(i), w.t(i / 2), 1);
            w.toStep(10);
            new MarketEngine(new RandomDiceRoller(new Random(6))).raceMarket(w.world);
            SeatContract contract = w.world.raceContractOf(prospect.getId(), YEAR + 1, 1).get();
            assertEquals(w.t(0), contract.getTeamId());
            long ask = FinanceEngine.salaryAsk(w.world, prospect.getId(), w.t(0));
            assertTrue(ask > TestWorld.MIN_SALARY);
            assertEquals(ask, contract.salaryFor(YEAR + 1));   // the driver is paid their ask...
            SeatContract.Subsidy subsidy = contract.getSubsidy().get();
            assertEquals(w.o(1), subsidy.organizationId());
            assertTrue(subsidy.amounts().stream().allMatch(a -> a == ask - TestWorld.MIN_SALARY));   // ...the academy covers the gap...
            assertEquals(TestWorld.MIN_SALARY, contract.salaryFor(YEAR + 1) - contract.subsidyFor(YEAR + 1));   // ...and the team pays the minimum
        }
    }

    @Nested class WorldRules {
        // 1.3: no sideways moves under contract; they wait for the contract to end
        @Test void contractedDriversDontMoveSideways(){
            TestWorld w = new TestWorld();
            SeatContract long_ = sign(w, w.d(0), w.t(0), 4);
            for(int i = 1; i < 6; i++)
                sign(w, w.d(i), w.t(i / 2), 1);
            closed(w);
            w.toStep(10);
            w.world.terminateContract(long_.getId(), ContractEndReason.PROMOTED);
            Exception e = assertThrows(IllegalArgumentException.class, () -> sign(w, w.d(0), w.t(1), 1));
            assertEquals("Driver 0 left a seat in Formula to move, so can only sign a step up from it", e.getMessage());
        }
        @Test void moversOnlyGoUp(){
            TestWorld w = new TestWorld();
            w.addJunior();
            w.signFullGrid();
            for(int i = 0; i < 6; i++)
                sign(w, w.d(6 + i), w.t(3 + i / 2), 2);
            closed(w);
            w.toStep(10);
            SeatContract junior = w.world.raceContractOf(w.d(6), YEAR + 1, 1).get();
            w.world.terminateContract(junior.getId(), ContractEndReason.PROMOTED);
            assertThrows(IllegalArgumentException.class, () -> sign(w, w.d(6), w.t(4), 1));   // same tier: not a step up
            assertDoesNotThrow(() -> sign(w, w.d(6), w.t(0), 1));
        }
        @Test void injuredFreeAgentsWithinTenPercent(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR + 1, 2, AbsenceReason.INJURY);   // misses 2 races next season
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.defaultRaces = 10;   // 10% of 10 races: may miss 1
            w.toStep(10);
            Exception e = assertThrows(IllegalArgumentException.class, () -> sign(w, w.d(0), w.t(1), 1));
            assertEquals("Driver 0 will miss 2 races; an injured free agent may miss at most 1", e.getMessage());
        }
    }

    @Nested class ReserveMarket {
        @Test void tierOneTeamsSignTwoReserves(){
            TestWorld w = new TestWorld();
            for(int i = 0; i < 6; i++)
                w.world.addDriver("Spare " + i, 2000, Nationality.GBR, Gender.MALE, 0.8, TestWorld.NEUTRAL, false);
            w.signFullGrid();
            closed(w);
            w.toStep(11);
            List<SeatContract> reserves = new MarketEngine(new RandomDiceRoller(new Random(7))).reserveMarket(w.world);
            assertEquals(6, reserves.size());
            for(Team team : w.world.activeTeamsIn(w.formula.getId()))
                assertEquals(2, w.world.reservesOf(team.getId(), YEAR + 1, 1).size());
            for(SeatContract reserve : reserves){
                assertEquals(1, reserve.lengthInSeasons());
                assertFalse(w.world.raceDriversOf(reserve.getTeamId(), YEAR + 1, 1).contains(reserve.getDriverId()));
                assertTrue(reserve.salaryFor(YEAR + 1) >= TestWorld.MIN_RESERVE_SALARY);
            }
        }
        @Test void onlyTierOne(){
            TestWorld w = new TestWorld();
            w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            closed(w);
            w.toStep(11);
            for(SeatContract reserve : new MarketEngine(new RandomDiceRoller(new Random(8))).reserveMarket(w.world))
                assertTrue(w.world.series(w.world.team(reserve.getTeamId()).getSeriesId()).isTopTier());
        }
    }

    @Nested class Valuations {
        @Test void driversPreferTheTopTier(){
            TestWorld w = new TestWorld();
            w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            closed(w);
            w.toStep(10);
            MarketEngine market = new MarketEngine(new RandomDiceRoller(new Random(9)));
            assertTrue(market.seatValue(w.world, w.d(6), w.teams.get(2), TestWorld.MIN_SALARY) > market.seatValue(w.world, w.d(6), w.teams.get(3), TestWorld.MIN_SALARY));
        }
        // 1.1: driver 6 raced for Junior 0 (organization 0) last season. Team 0, also
        // organization 0, values them 0.08 higher than team 2 does; an academy member gets
        // the bigger academy bonus instead, not both.
        @Test void organizationLoyaltyIsSmallerThanTheAcademyBonus(){
            TestWorld w = new TestWorld();
            w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            closed(w);
            w.toStep(10);
            MarketEngine market = new MarketEngine(new FixedDiceRoller().fractions(0.5, 0.5, 0.5, 0.5));   // no random factor
            double own = market.teamValue(w.world, w.teams.get(0), w.d(6));
            double other = market.teamValue(w.world, w.teams.get(2), w.d(6));
            assertEquals(0.08, own - other, 1e-9);
            assertEquals(0.25, w.world.getRules().market().academyBonus());
            assertEquals(0.4, w.world.getRules().market().academyLoyalty());
            assertEquals(java.util.List.of(4, 4, 3, 3, 2, 2, 1, 0), w.world.getRules().academy().offersByStyle());
        }
        @Test void teamsValueRatingAndPotential(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            closed(w);
            w.toStep(10);
            MarketEngine market = new MarketEngine(new FixedDiceRoller().fractions(0.5, 0.5));   // no random factor
            assertTrue(market.teamValue(w.world, w.teams.get(0), w.d(0)) > market.teamValue(w.world, w.teams.get(0), w.d(5)));
        }
    }
}
