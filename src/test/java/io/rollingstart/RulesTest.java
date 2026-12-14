package io.rollingstart;

import static io.rollingstart.FinishStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class RulesTest {
    @Test void defaultsBuild(){
        Rules rules = Rules.defaults();
        assertEquals(100, rules.race().dieSides());
        assertEquals(3, rules.universe().minTeamsFloor());
    }
    @Test void missingGroup(){
        assertThrows(IllegalArgumentException.class, () ->
            new Rules(null, TimingRules.defaults(), InjuryRules.defaults(), ProgressionRules.defaults(), RetirementRules.defaults(), GenerationRules.defaults(), ContractRules.defaults(), FinanceRules.defaults(), UniverseRules.defaults(), CareerRules.defaults(), MarketRules.defaults(), EconomyRules.defaults(), AcademyRules.defaults(), MidSeasonRules.defaults(), CarNumberRules.defaults(), HallOfFameRules.defaults()));
    }

    @Nested
    class Race{
        RaceRules rules = RaceRules.defaults();

        // DNF ranges scale with the square root of distance ÷ 300 km; finishing gives way
        @Test void dnfRangesScaleWithDistance(){
            assertEquals(rules.raceRolls(), rules.rollsFor(300));
            assertEquals(List.of(new RollRange(DNS, 1, 1), new RollRange(DSQ, 2, 2), new RollRange(DNF_NOT_CLASSIFIED, 3, 8),
                new RollRange(DNF_CLASSIFIED, 9, 13), new RollRange(FINISHED, 14, 100)), rules.rollsFor(600));   // 8 × √2 ≈ 11
            assertEquals(List.of(new RollRange(DNS, 1, 1), new RollRange(DSQ, 2, 2), new RollRange(DNF_NOT_CLASSIFIED, 3, 5),
                new RollRange(DNF_CLASSIFIED, 6, 8), new RollRange(FINISHED, 9, 100)), rules.rollsFor(150));     // 8 × √½ ≈ 6
            assertEquals(new RollRange(FINISHED, 28, 100), rules.rollsFor(5_000).get(4));                      // capped at 25
            assertEquals(new RollRange(FINISHED, 4, 100), rules.rollsFor(0.1).get(rules.rollsFor(0.1).size() - 1));   // never below 1
            assertEquals(DNF_CLASSIFIED, rules.statusFor(12, 600));
            assertEquals(FINISHED, rules.statusFor(12, 300));
            assertThrows(IllegalArgumentException.class, () -> rules.rollsFor(0));
        }
        @Test void aReferenceOfZeroTurnsScalingOff(){
            RaceRules flat = new RaceRules(100, 1, 10.0, rules.raceRolls(), 0, 25);
            assertEquals(rules.raceRolls(), flat.rollsFor(5_000));
            assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, 10.0, rules.raceRolls(), -1, 25));
            assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, 10.0, rules.raceRolls(), 300, -1));
        }
        @Test void defaultRollTable(){
            assertEquals(DNS, rules.statusFor(1));
            assertEquals(DSQ, rules.statusFor(2));
            assertEquals(DNF_NOT_CLASSIFIED, rules.statusFor(3));
            assertEquals(DNF_NOT_CLASSIFIED, rules.statusFor(6));
            assertEquals(DNF_CLASSIFIED, rules.statusFor(7));
            assertEquals(DNF_CLASSIFIED, rules.statusFor(10));
            assertEquals(FINISHED, rules.statusFor(11));
            assertEquals(FINISHED, rules.statusFor(100));
        }
        @Test void dnq(){
            assertTrue(rules.isDnq(1));
            assertFalse(rules.isDnq(2));
        }
        @Test void rollOutOfRange(){
            assertThrows(IllegalArgumentException.class, () -> rules.statusFor(0));
            assertThrows(IllegalArgumentException.class, () -> rules.statusFor(101));
            assertThrows(IllegalArgumentException.class, () -> rules.isDnq(101));
            assertFalse(rules.isValidRoll(101));
        }
        @Test void dnqCanBeDisabled(){
            RaceRules noDnq = new RaceRules(100, 0, 10.0, rules.raceRolls());
            assertFalse(noDnq.isDnq(1));
        }
        @Test void gapRejected(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, 10.0, List.of(
                new RollRange(DNS, 1, 1), new RollRange(FINISHED, 3, 100))));
            assertEquals("Race roll ranges must be in order with no gaps or overlaps", e.getMessage());
        }
        @Test void overlapRejected(){
            assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, 10.0, List.of(
                new RollRange(DNS, 1, 5), new RollRange(FINISHED, 5, 100))));
        }
        @Test void mustReachDieSize(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, 10.0, List.of(
                new RollRange(DNS, 1, 1), new RollRange(FINISHED, 2, 99))));
            assertEquals("Race roll ranges must end at the die size", e.getMessage());
        }
        @Test void dnqNotARaceStatus(){
            assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, 10.0, List.of(
                new RollRange(DNQ, 1, 1), new RollRange(FINISHED, 2, 100))));
        }
        @Test void duplicateStatus(){
            assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, 10.0, List.of(
                new RollRange(FINISHED, 1, 50), new RollRange(FINISHED, 51, 100))));
        }
        @Test void finishingRequired(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, 10.0, List.of(
                new RollRange(DNS, 1, 100))));
            assertEquals("Race roll ranges must include finishing", e.getMessage());
        }
        @Test void dnqRollRange(){
            assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 100, 10.0, rules.raceRolls()));
            assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, -1, 10.0, rules.raceRolls()));
        }
        @Test void rollRangeChecks(){
            assertThrows(IllegalArgumentException.class, () -> new RollRange(DNS, 0, 1));
            assertThrows(IllegalArgumentException.class, () -> new RollRange(DNS, 5, 4));
            assertThrows(IllegalArgumentException.class, () -> new RollRange(null, 1, 1));
        }
        @Test void tableUnmodifiable(){
            assertThrows(UnsupportedOperationException.class, () -> rules.raceRolls().clear());
        }
    }

    @Nested
    class Universe{
        @Test void defaults(){
            UniverseRules rules = UniverseRules.defaults();
            assertEquals(3, rules.minTeamsFloor());
            assertEquals(0.10, rules.expansionChance());   // 1.2: per open place
            assertEquals(2, rules.maxExpansionsPerSeries());
        }
        @Test void invalid(){
            assertThrows(IllegalArgumentException.class, () -> new UniverseRules(0, 0.2, 1));
            assertThrows(IllegalArgumentException.class, () -> new UniverseRules(3, 1.2, 1));
            assertThrows(IllegalArgumentException.class, () -> new UniverseRules(3, 0.2, -1));
        }
    }

    @Nested
    class Career{
        CareerRules rules = CareerRules.defaults();

        @Test void contractLengths(){
            assertFalse(rules.isValidContractLength(ContractType.RACE, 0));
            assertTrue(rules.isValidContractLength(ContractType.RACE, 1));
            assertTrue(rules.isValidContractLength(ContractType.RACE, 4));
            assertFalse(rules.isValidContractLength(ContractType.RACE, 5));
            assertTrue(rules.isValidContractLength(ContractType.RESERVE, 1));
            assertFalse(rules.isValidContractLength(ContractType.RESERVE, 2));
            assertThrows(IllegalArgumentException.class, () -> rules.isValidContractLength(null, 1));
        }
        @Test void academyAndReserveDefaults(){
            assertEquals(23, rules.academyMaxJoinAge());
            assertEquals(26, rules.academyExitAge());
            assertEquals(2, rules.maxReservesPerTeam());
            assertEquals(2, rules.underperformancePlaces());
            assertEquals(2, rules.academyDropChanceAfter());
            assertEquals(3, rules.academyDropCertainAfter());
            assertEquals(10, rules.minRookies());
        }
        @Test void injuredFreeAgentRoundsHalfUp(){
            assertEquals(2, rules.maxInjuredRacesToSign(22));   // 2.2
            assertEquals(2, rules.maxInjuredRacesToSign(15));   // 1.5
            assertEquals(1, rules.maxInjuredRacesToSign(14));   // 1.4
            assertEquals(1, rules.maxInjuredRacesToSign(5));    // 0.5
            assertEquals(0, rules.maxInjuredRacesToSign(4));    // 0.4
            assertThrows(IllegalArgumentException.class, () -> rules.maxInjuredRacesToSign(0));
        }
        @Test void invalid(){
            assertThrows(IllegalArgumentException.class, () -> new CareerRules(2, 1, 1, 2, 23, 26, 2, 2, 3, 2, 23, 10, 0.1));
            assertThrows(IllegalArgumentException.class, () -> new CareerRules(1, 4, 1, 2, 26, 26, 2, 2, 3, 2, 23, 10, 0.1));
            assertThrows(IllegalArgumentException.class, () -> new CareerRules(1, 4, 1, 2, 23, 26, 2, 3, 2, 2, 23, 10, 0.1));
            assertThrows(IllegalArgumentException.class, () -> new CareerRules(1, 4, 1, 2, 23, 26, 2, 2, 3, 2, 23, 10, 1.5));
        }
    }

    @Nested
    class Market{
        @Test void defaults(){
            MarketRules rules = MarketRules.defaults();
            assertEquals(0.85, rules.teamValuationMin());
            assertEquals(1.15, rules.teamValuationMax());
            assertEquals(0.92, rules.driverValuationMin());
            assertEquals(1.08, rules.driverValuationMax());
        }
        @Test void invalid(){
            assertThrows(IllegalArgumentException.class, () -> new MarketRules(1.2, 1.1, 0.9, 1.1, 0.1, 0.5, 0.15, 0.1, 0.6, 0.5, 0.3, 0.1, 0.2, 0.5, 0.5));
            assertThrows(IllegalArgumentException.class, () -> new MarketRules(0, 1.1, 0.9, 1.1, 0.1, 0.5, 0.15, 0.1, 0.6, 0.5, 0.3, 0.1, 0.2, 0.5, 0.5));
        }
    }

    @Nested
    class Economy{
        EconomyRules rules = EconomyRules.defaults();

        // 2.0: prestige, tier and spec decide a series' size, not the tiers below it
        @Test void seriesSizes(){
            assertEquals(8_000_000, rules.seriesSize(1, 1, false));
            assertEquals(6_400_000, rules.seriesSize(1, 1, true));
            assertEquals(2_800_000, rules.seriesSize(1, 2, false));
            assertEquals(980_000, rules.seriesSize(1, 3, false));
            assertEquals(490_000, rules.seriesSize(1, 4, false));
            assertEquals(1_000_000, rules.seriesSize(0.25, 1, false));   // 0.25 ^ 1.5 = 1/8
            assertEquals(EconomyRules.SMALLEST, rules.seriesSize(0.01, 9, true));
            assertThrows(IllegalArgumentException.class, () -> rules.seriesSize(1, 0, false));
        }
        @Test void seriesIncome(){
            assertEquals(850_000, rules.tierIncome(500_000, 1, 2));
            assertEquals(1_000_000, rules.tierIncome(500_000, 1, 4));
            assertEquals(1_000_000, rules.tierIncome(500_000, 1, 10));   // like the running costs
            assertEquals(575_000, rules.tierIncome(500_000, 2, 2));      // lower series earn less
            assertEquals(575_000, rules.tierIncome(500_000, 4, 2));
        }
        @Test void roomForPay(){
            // $850k + $750k, with 5 + 10 + 5% sponsorship, less $575k to run two cars
            assertEquals(1_345_000, rules.payRoom(500_000, 1, 2, 1, 10));
            assertTrue(rules.payRoom(500_000, 1, 2, 5.5, 10) < 1_345_000);
            assertTrue(rules.payRoom(500_000, 2, 10, 20, 20) >= 0);
        }
        @Test void prizeMoneyLadder(){
            assertEquals(750_000, rules.prizeMoney(500_000, 1, 10));
            assertEquals(687_500, rules.prizeMoney(500_000, 2, 10));
            assertEquals(187_500, rules.prizeMoney(500_000, 10, 10));
            assertEquals(187_500, rules.prizeMoney(500_000, 26, 26));   // the steps shrink in bigger grids
            assertEquals(750_000, rules.prizeMoney(500_000, 1, 26));
            assertTrue(rules.prizeMoney(500_000, 13, 26) > rules.prizeMoney(500_000, 14, 26));
            assertThrows(IllegalArgumentException.class, () -> rules.prizeMoney(500_000, 0, 10));
        }
        @Test void minimumSalary(){
            assertEquals(125_000, rules.minimumSalary(500_000, 2));
            assertEquals(83_333, rules.minimumSalary(500_000, 3));
            assertEquals(250_000, rules.minimumSalary(500_000, 1));
            assertThrows(IllegalArgumentException.class, () -> rules.minimumSalary(500_000, 0));
        }
        @Test void minimumReserveSalary(){
            assertEquals(100_000, rules.minimumReserveSalary(200_000));
            assertEquals(66_667, rules.minimumReserveSalary(133_333));
        }
        @Test void invalid(){
            assertThrows(IllegalArgumentException.class, () -> new EconomyRules(0, 1.5, 0.35, 0.5, 0.8, 0.15, 0.7, 2, 1.5, 0.125, 0.05, 0.05, 0.1, 0.1, 0.8, 0.5, 0.5, 0.25, 4));
            assertThrows(IllegalArgumentException.class, () -> new EconomyRules(500_000, 1.5, 0.35, 0.5, 0.8, 0.15, 0.7, -1, 1.5, 0.125, 0.05, 0.05, 0.1, 0.1, 0.8, 0.5, 0.5, 0.25, 4));
            assertThrows(IllegalArgumentException.class, () -> new EconomyRules(500_000, 1.5, 0.35, 0.5, 0.8, 0.15, 0.7, 2, 1.5, 0.125, 1.05, 0.05, 0.1, 0.1, 0.8, 0.5, 0.5, 0.25, 4));
            assertThrows(IllegalArgumentException.class, () -> new EconomyRules(500_000, 1.5, 0.35, 0.5, 0.8, 0.15, 0.7, Double.NaN, 1.5, 0.125, 0.05, 0.05, 0.1, 0.1, 0.8, 0.5, 0.5, 0.25, 4));
        }
    }

    @org.junit.jupiter.api.Nested class GridBonusAndTiming {
        @Test void gridBonusFallsInEqualSteps(){
            RaceRules race = RaceRules.defaults();
            assertEquals(10.0, race.gridBonusPercent(1, 5));
            assertEquals(7.5, race.gridBonusPercent(2, 5));
            assertEquals(0.0, race.gridBonusPercent(5, 5));
            assertEquals(0.0, race.gridBonusPercent(1, 1));
            assertEquals(3.33, race.gridBonusPercent(3, 4));
            assertThrows(IllegalArgumentException.class, () -> race.gridBonusPercent(6, 5));
            assertThrows(IllegalArgumentException.class, () -> new RaceRules(100, 1, -1, race.raceRolls()));
        }
        @Test void timingDefaults(){
            TimingRules timing = TimingRules.defaults();
            assertEquals(210, timing.speedKmh(TrackType.ROAD, 5000, 1));
            assertEquals(280, timing.speedKmh(TrackType.OVAL, 4000, 1));
            assertEquals(160, timing.speedKmh(TrackType.STREET, 3000, 1));
            assertEquals(203.7, timing.speedKmh(TrackType.ROAD, 5000, 2), 1e-9);
            assertEquals(85_714.2857, timing.lapMillis(5000, TrackType.ROAD, 1), 1e-3);
        }
        @Test void shortOvalsAreSlower(){
            TimingRules timing = TimingRules.defaults();
            assertEquals(280, timing.speedKmh(TrackType.OVAL, 4023, 1));            // superspeedways run full speed
            assertEquals(139.2, timing.speedKmh(TrackType.OVAL, 847, 1), 0.1);      // Martinsville: about half
            assertEquals(226.6, timing.speedKmh(TrackType.OVAL, 2500, 1), 0.1);
            assertEquals(21_900, timing.lapMillis(847, TrackType.OVAL, 1), 100);     // about a 22-second lap
            assertEquals(210, timing.speedKmh(TrackType.ROAD, 847, 1));             // only ovals depend on length
        }
        @Test void classifiedDnfWindow(){
            TimingRules timing = TimingRules.defaults();
            assertEquals(8, timing.classifiedDnfMinLaps(10));
            assertEquals(3, timing.classifiedDnfMinLaps(4));
            assertEquals(0, timing.classifiedDnfMinLaps(1));
        }
        @Test void timingValidation(){
            assertThrows(IllegalArgumentException.class, () -> new TimingRules(0, 210, 160, 0.03, 4000, 0.45, 0.05, 0.2, 0.1, 0.5, 0.02, 0.75));
            assertThrows(IllegalArgumentException.class, () -> new TimingRules(280, 210, 160, 1.0, 4000, 0.45, 0.05, 0.2, 0.1, 0.5, 0.02, 0.75));
            assertThrows(IllegalArgumentException.class, () -> new TimingRules(280, 210, 160, 0.03, 4000, 0.45, 0.05, 0.2, 0.5, 0.1, 0.02, 0.75));
            assertThrows(IllegalArgumentException.class, () -> new TimingRules(280, 210, 160, 0.03, 4000, 0.45, 0.05, 0.2, 0.1, 0.5, 0.02, 1.0));
            assertThrows(IllegalArgumentException.class, () -> new TimingRules(280, 210, 160, 0.03, 0, 0.45, 0.05, 0.2, 0.1, 0.5, 0.02, 0.75));
            assertThrows(IllegalArgumentException.class, () -> new TimingRules(280, 210, 160, 0.03, 4000, 1.5, 0.05, 0.2, 0.1, 0.5, 0.02, 0.75));
        }
    }
}
