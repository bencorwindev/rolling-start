package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class SeatContractTest {
    // Race contract, 2026 round 1 through 2027
    private static SeatContract race(){
        return new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2027, List.of(400_000L, 450_000L), false, false, Optional.empty());
    }
    private static SeatContract reserve(){
        return new SeatContract(2, 10, 20, ContractType.RESERVE, 2026, 1, 2026, List.of(200_000L), false, false, Optional.empty());
    }

    @Nested
    class Construction{
        @Test void validRace(){
            SeatContract contract = race();
            assertEquals(10, contract.getDriverId());
            assertEquals(20, contract.getTeamId());
            assertEquals(ContractType.RACE, contract.getType());
            assertEquals(2, contract.lengthInSeasons());
            assertEquals(List.of(400_000L, 450_000L), contract.getSalaries());
            assertFalse(contract.isTerminated());
            assertTrue(contract.getEndReason().isEmpty());
            assertTrue(contract.getSubsidy().isEmpty());
        }
        @Test void validReserve(){
            assertEquals(1, reserve().lengthInSeasons());
        }
        @Test void nullType(){
            assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, null, 2026, 1, 2026, List.of(1L), false, false, Optional.empty()));
        }
        @Test void startRoundZero(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RACE, 2026, 0, 2026, List.of(1L), false, false, Optional.empty()));
            assertEquals("Start round must be at least 1", e.getMessage());
        }
        @Test void midSeasonStart(){
            SeatContract contract = new SeatContract(1, 10, 20, ContractType.RACE, 2026, 6, 2026, List.of(1L), false, false, Optional.empty());
            assertEquals(6, contract.getStartRound());
        }
        @Test void endBeforeStart(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2025, List.of(1L), false, false, Optional.empty()));
            assertEquals("End season must not be before start season", e.getMessage());
        }
        @Test void raceFourSeasonsAllowed(){
            SeatContract contract = new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2029, List.of(1L, 1L, 1L, 1L), false, false, Optional.empty());
            assertEquals(4, contract.lengthInSeasons());
        }
        @Test void lengthLimitsAreWorldsCheck(){
            // Rules limits (1-4 race seasons, 1 reserve season by default) are checked by World
            assertEquals(5, new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2030, List.of(1L, 1L, 1L, 1L, 1L), false, false, Optional.empty()).lengthInSeasons());
            assertEquals(2, new SeatContract(1, 10, 20, ContractType.RESERVE, 2026, 1, 2027, List.of(1L, 1L), false, false, Optional.empty()).lengthInSeasons());
        }
        @Test void salaryCountMismatch(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2027, List.of(1L), false, false, Optional.empty()));
            assertEquals("There must be one salary per contract season", e.getMessage());
        }
        @Test void nullSalaries(){
            assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2026, null, false, false, Optional.empty()));
        }
        @Test void nullSalaryEntry(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2027, Arrays.asList(1L, null), false, false, Optional.empty()));
            assertEquals("Salaries cannot contain null values", e.getMessage());
        }
        @Test void negativeSalary(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2026, List.of(-1L), false, false, Optional.empty()));
            assertEquals("Salaries cannot be negative", e.getMessage());
        }
        @Test void zeroSalaryAllowed(){
            assertEquals(0, new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2026, List.of(0L), false, false, Optional.empty()).salaryFor(2026));
        }
        @Test void salariesCopied(){
            List<Long> salaries = new ArrayList<>(List.of(1L, 2L));
            SeatContract contract = new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2027, salaries, false, false, Optional.empty());
            salaries.set(0, 99L);
            assertEquals(1L, contract.salaryFor(2026));
            assertThrows(UnsupportedOperationException.class, () -> contract.getSalaries().set(0, 5L));
        }
        @Test void racePayDriverAndReleaseClause(){
            SeatContract contract = new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2026, List.of(1L), true, true, Optional.empty());
            assertTrue(contract.isPayDriver());
            assertTrue(contract.hasReleaseClause());
        }
        @Test void reservePayDriverRejected(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RESERVE, 2026, 1, 2026, List.of(1L), true, false, Optional.empty()));
            assertEquals("Only race contracts can have pay driver status or a release clause", e.getMessage());
        }
        @Test void reserveReleaseClauseRejected(){
            assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RESERVE, 2026, 1, 2026, List.of(1L), false, true, Optional.empty()));
        }
        @Test void subsidyNeverExceedsTheSalary(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new SeatContract(1, 2, 3, ContractType.RACE, 2026, 1, 2026, List.of(100L), false, false,
                Optional.of(new SeatContract.Subsidy(5, List.of(150L)))));
            assertEquals("A subsidy can't be more than that season's salary", e.getMessage());
        }
        @Test void nullSubsidyOptional(){
            assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2026, List.of(1L), false, false, null));
        }
    }

    @Nested
    class Subsidies{
        @Test void validSubsidy(){
            SeatContract contract = new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2027, List.of(100L, 100L), false, false,
                Optional.of(new SeatContract.Subsidy(5, List.of(30L, 40L))));
            assertEquals(5, contract.getSubsidy().orElseThrow().organizationId());
            assertEquals(30, contract.subsidyFor(2026));
            assertEquals(40, contract.subsidyFor(2027));
        }
        @Test void noSubsidyIsZero(){
            assertEquals(0, race().subsidyFor(2026));
        }
        @Test void subsidyCountMismatch(){
            Exception e = assertThrows(IllegalArgumentException.class, () ->
                new SeatContract(1, 10, 20, ContractType.RACE, 2026, 1, 2027, List.of(100L, 100L), false, false,
                    Optional.of(new SeatContract.Subsidy(5, List.of(30L)))));
            assertEquals("There must be one subsidy amount per contract season", e.getMessage());
        }
        @Test void emptyAmounts(){
            assertThrows(IllegalArgumentException.class, () -> new SeatContract.Subsidy(5, List.of()));
        }
        @Test void negativeAmount(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new SeatContract.Subsidy(5, List.of(-1L)));
            assertEquals("Subsidy amounts cannot be negative", e.getMessage());
        }
        @Test void nullAmount(){
            assertThrows(IllegalArgumentException.class, () -> new SeatContract.Subsidy(5, Arrays.asList(1L, null)));
        }
        @Test void amountsCopied(){
            List<Long> amounts = new ArrayList<>(List.of(1L));
            SeatContract.Subsidy subsidy = new SeatContract.Subsidy(5, amounts);
            amounts.set(0, 9L);
            assertEquals(1L, subsidy.amounts().get(0));
        }
    }

    @Nested
    class Seasons{
        @Test void salaryForEachSeason(){
            assertEquals(400_000, race().salaryFor(2026));
            assertEquals(450_000, race().salaryFor(2027));
        }
        @Test void salaryOutsideContract(){
            assertThrows(IllegalArgumentException.class, () -> race().salaryFor(2025));
            assertThrows(IllegalArgumentException.class, () -> race().salaryFor(2028));
        }
        @Test void activeWithinTerm(){
            SeatContract contract = race();
            assertTrue(contract.isActiveIn(2026, 1));
            assertTrue(contract.isActiveIn(2027, 20));
            assertFalse(contract.isActiveIn(2025, 20));
            assertFalse(contract.isActiveIn(2028, 1));
        }
        @Test void midSeasonStartNotActiveBefore(){
            SeatContract contract = new SeatContract(1, 10, 20, ContractType.RACE, 2026, 6, 2026, List.of(1L), false, false, Optional.empty());
            assertFalse(contract.isActiveIn(2026, 5));
            assertTrue(contract.isActiveIn(2026, 6));
        }
    }

    @Nested
    class Termination{
        @Test void midSeasonDrop(){
            SeatContract contract = race();
            contract.terminate(2026, 8, ContractEndReason.DROPPED);
            assertTrue(contract.isTerminated());
            assertEquals(ContractEndReason.DROPPED, contract.getEndReason().orElseThrow());
            assertTrue(contract.isActiveIn(2026, 8));
            assertFalse(contract.isActiveIn(2026, 9));
            assertFalse(contract.isActiveIn(2027, 1));
        }
        @Test void offseasonTermination(){
            SeatContract contract = race();
            contract.terminate(2027, 0, ContractEndReason.BARRED_CHAMPION);
            assertTrue(contract.isActiveIn(2026, 20));
            assertFalse(contract.isActiveIn(2027, 1));
        }
        @Test void terminateBeforeFirstRaceOfMidSeasonSigning(){
            SeatContract contract = new SeatContract(1, 10, 20, ContractType.RACE, 2026, 6, 2026, List.of(1L), false, false, Optional.empty());
            contract.terminate(2026, 5, ContractEndReason.RETIRED);
            assertFalse(contract.isActiveIn(2026, 6));
        }
        @Test void terminateBeforeStartRejected(){
            SeatContract contract = new SeatContract(1, 10, 20, ContractType.RACE, 2026, 6, 2026, List.of(1L), false, false, Optional.empty());
            Exception e = assertThrows(IllegalArgumentException.class, () -> contract.terminate(2026, 4, ContractEndReason.RETIRED));
            assertEquals("Contract cannot end before it starts", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> race().terminate(2025, 10, ContractEndReason.RETIRED));
        }
        @Test void terminateAfterEndSeasonRejected(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> race().terminate(2028, 0, ContractEndReason.RETIRED));
            assertEquals("Contract cannot end after its end season", e.getMessage());
        }
        @Test void negativeRoundRejected(){
            assertThrows(IllegalArgumentException.class, () -> race().terminate(2026, -1, ContractEndReason.RETIRED));
        }
        @Test void nullReasonRejected(){
            assertThrows(IllegalArgumentException.class, () -> race().terminate(2026, 3, null));
        }
        @Test void cannotTerminateTwice(){
            SeatContract contract = race();
            contract.terminate(2026, 3, ContractEndReason.PROMOTED);
            assertThrows(IllegalStateException.class, () -> contract.terminate(2026, 5, ContractEndReason.DROPPED));
            assertEquals(3, contract.getTerminatedLastRound());
        }
    }

    @Test void toStringContents(){
        SeatContract contract = race();
        assertEquals("Race contract 1: driver 10, team 20, 2026 round 1 to 2027", contract.toString());
        contract.terminate(2026, 8, ContractEndReason.DROPPED);
        assertEquals("Race contract 1: driver 10, team 20, 2026 round 1 to 2027, ended 2026 after round 8 (Dropped)", contract.toString());
    }
    @Test void equalityById(){
        SeatContract other = new SeatContract(1, 99, 98, ContractType.RESERVE, 2030, 1, 2030, List.of(1L), false, false, Optional.empty());
        assertEquals(race(), other);
        assertEquals(race().hashCode(), other.hashCode());
        assertNotEquals(race(), reserve());
    }
}
