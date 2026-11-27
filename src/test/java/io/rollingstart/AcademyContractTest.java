package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class AcademyContractTest {
    private static AcademyContract valid(){
        return new AcademyContract(1, 10, 5, 2026);
    }

    @Test void validInputs(){
        AcademyContract contract = valid();
        assertEquals(10, contract.getDriverId());
        assertEquals(5, contract.getOrganizationId());
        assertEquals(2026, contract.getJoinedSeason());
        assertFalse(contract.hasExited());
        assertTrue(contract.getExitReason().isEmpty());
    }
    @Test void activeWhileOpen(){
        AcademyContract contract = valid();
        assertFalse(contract.isActiveIn(2025));
        assertTrue(contract.isActiveIn(2026));
        assertTrue(contract.isActiveIn(2040));
    }
    @Test void exit(){
        AcademyContract contract = valid();
        contract.exit(2028, AcademyExitReason.GRADUATED);
        assertTrue(contract.hasExited());
        assertEquals(2028, contract.getExitSeason());
        assertEquals(AcademyExitReason.GRADUATED, contract.getExitReason().orElseThrow());
        assertTrue(contract.isActiveIn(2028));
        assertFalse(contract.isActiveIn(2029));
    }
    @Test void exitInJoinedSeason(){
        AcademyContract contract = valid();
        contract.exit(2026, AcademyExitReason.ORGANIZATION_INACTIVE);
        assertTrue(contract.isActiveIn(2026));
        assertFalse(contract.isActiveIn(2027));
    }
    @Test void exitBeforeJoinRejected(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> valid().exit(2025, AcademyExitReason.DROPPED));
        assertEquals("Exit season must not be before joined season", e.getMessage());
    }
    @Test void nullReasonRejected(){
        assertThrows(IllegalArgumentException.class, () -> valid().exit(2027, null));
    }
    @Test void cannotExitTwice(){
        AcademyContract contract = valid();
        contract.exit(2027, AcademyExitReason.AGE_LIMIT);
        assertThrows(IllegalStateException.class, () -> contract.exit(2028, AcademyExitReason.NO_SEAT));
        assertEquals(AcademyExitReason.AGE_LIMIT, contract.getExitReason().orElseThrow());
    }
    @Test void toStringContents(){
        AcademyContract contract = valid();
        assertEquals("Academy contract 1: driver 10, organization 5, joined 2026", contract.toString());
        contract.exit(2028, AcademyExitReason.NO_SEAT);
        assertEquals("Academy contract 1: driver 10, organization 5, joined 2026, left 2028 (No seat)", contract.toString());
    }
    @Test void equalityById(){
        assertEquals(valid(), new AcademyContract(1, 99, 98, 2000));
        assertEquals(valid().hashCode(), new AcademyContract(1, 99, 98, 2000).hashCode());
        assertNotEquals(valid(), new AcademyContract(2, 10, 5, 2026));
    }
}
