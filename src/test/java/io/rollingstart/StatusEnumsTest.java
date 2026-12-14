package io.rollingstart;

import static io.rollingstart.FinishStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class StatusEnumsTest {
    private static Set<FinishStatus> where(java.util.function.Predicate<FinishStatus> test){
        Set<FinishStatus> result = EnumSet.noneOf(FinishStatus.class);
        for(FinishStatus status : FinishStatus.values())
            if(test.test(status))
                result.add(status);
        return result;
    }

    @Nested
    class FinishStatusTest{
        @Test void listingOrder(){
            assertEquals(List.of(FINISHED, DNF_CLASSIFIED, DNF_NOT_CLASSIFIED, DNS, DNQ, DSQ), Arrays.asList(FinishStatus.values()));
        }
        @Test void naturalOrderSortsForListing(){
            List<FinishStatus> statuses = new ArrayList<>(List.of(DSQ, DNS, FINISHED, DNQ, DNF_NOT_CLASSIFIED, DNF_CLASSIFIED));
            Collections.sort(statuses);
            assertEquals(List.of(FINISHED, DNF_CLASSIFIED, DNF_NOT_CLASSIFIED, DNS, DNQ, DSQ), statuses);
        }
        @Test void classified(){
            assertEquals(EnumSet.of(FINISHED, DNF_CLASSIFIED), where(FinishStatus::isClassified));
        }
        @Test void fastestLapEligible(){
            assertEquals(EnumSet.of(FINISHED, DNF_CLASSIFIED), where(FinishStatus::isEligibleForFastestLap));
        }
        @Test void racePosition(){
            assertEquals(EnumSet.of(FINISHED, DNF_CLASSIFIED, DNF_NOT_CLASSIFIED, DNS), where(FinishStatus::hasRacePosition));
        }
        @Test void positionedStatusesComeBeforeUnpositioned(){
            for(FinishStatus positioned : where(FinishStatus::hasRacePosition))
                for(FinishStatus unpositioned : where(s -> !s.hasRacePosition()))
                    assertTrue(positioned.compareTo(unpositioned) < 0, positioned + " before " + unpositioned);
        }
        @Test void ordersByScore(){
            assertEquals(EnumSet.of(FINISHED, DNF_CLASSIFIED, DNF_NOT_CLASSIFIED), where(FinishStatus::ordersByScore));
        }
        @Test void codes(){
            assertTrue(FINISHED.getCode().isEmpty());
            assertEquals("DNF", DNF_CLASSIFIED.getCode().orElseThrow());
            assertEquals("DNF", DNF_NOT_CLASSIFIED.getCode().orElseThrow());
            assertEquals("DNS", DNS.getCode().orElseThrow());
            assertEquals("DNQ", DNQ.getCode().orElseThrow());
            assertEquals("DSQ", DSQ.getCode().orElseThrow());
            assertEquals("Did not qualify", DNQ.getDisplayName());
        }
    }

    @Nested
    class ContractTypeTest{
        @Test void values(){
            assertEquals(List.of(ContractType.RACE, ContractType.RESERVE, ContractType.ENDURANCE), Arrays.asList(ContractType.values()));
        }
        @Test void displayNames(){
            assertEquals("Race", ContractType.RACE.getDisplayName());
            assertEquals("Reserve", ContractType.RESERVE.getDisplayName());
            assertEquals("Endurance seat", ContractType.ENDURANCE.getDisplayName());
        }
    }

    @Nested
    class AbsenceReasonTest{
        @Test void values(){
            assertEquals(List.of(AbsenceReason.INJURY, AbsenceReason.ILLNESS, AbsenceReason.CALL_UP, AbsenceReason.RESTED), Arrays.asList(AbsenceReason.values()));
        }
        @Test void medical(){
            assertTrue(AbsenceReason.INJURY.isMedical());
            assertTrue(AbsenceReason.ILLNESS.isMedical());
            assertFalse(AbsenceReason.CALL_UP.isMedical());
        }
        @Test void displayNames(){
            assertEquals("Call-up", AbsenceReason.CALL_UP.getDisplayName());
        }
    }
}
