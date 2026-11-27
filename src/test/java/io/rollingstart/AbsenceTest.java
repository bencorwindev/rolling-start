package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalLong;

import org.junit.jupiter.api.Test;

public class AbsenceTest {
    private static Absence injury(){
        return new Absence(1, 10, OptionalLong.of(20), 2026, 4, 2026, 6, AbsenceReason.INJURY);
    }

    @Test void validInputs(){
        Absence absence = injury();
        assertEquals(10, absence.getDriverId());
        assertEquals(20, absence.getTeamId().getAsLong());
        assertEquals(AbsenceReason.INJURY, absence.getReason());
        assertFalse(absence.carriesOver());
    }
    @Test void coversInclusiveRange(){
        Absence absence = injury();
        assertFalse(absence.covers(2026, 3));
        assertTrue(absence.covers(2026, 4));
        assertTrue(absence.covers(2026, 6));
        assertFalse(absence.covers(2026, 7));
        assertFalse(absence.covers(2025, 5));
        assertFalse(absence.covers(2027, 5));
    }
    @Test void singleRound(){
        Absence absence = new Absence(1, 10, OptionalLong.of(20), 2026, 4, 2026, 4, AbsenceReason.ILLNESS);
        assertTrue(absence.covers(2026, 4));
        assertFalse(absence.covers(2026, 5));
    }
    @Test void carriesOverIntoNextSeason(){
        Absence absence = new Absence(1, 10, OptionalLong.of(20), 2026, 18, 2027, 2, AbsenceReason.INJURY);
        assertTrue(absence.carriesOver());
        assertTrue(absence.covers(2026, 22));
        assertTrue(absence.covers(2027, 1));
        assertTrue(absence.covers(2027, 2));
        assertFalse(absence.covers(2027, 3));
        assertFalse(absence.covers(2026, 17));
    }
    @Test void freeAgentInjury(){
        Absence absence = new Absence(1, 10, OptionalLong.empty(), 2026, 4, 2027, 1, AbsenceReason.INJURY);
        assertTrue(absence.getTeamId().isEmpty());
    }
    @Test void nullTeamOptional(){
        assertThrows(IllegalArgumentException.class, () -> new Absence(1, 10, null, 2026, 4, 2026, 6, AbsenceReason.INJURY));
    }
    @Test void nullReason(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> new Absence(1, 10, OptionalLong.of(20), 2026, 4, 2026, 6, null));
        assertEquals("Reason must not be null", e.getMessage());
    }
    @Test void roundZero(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> new Absence(1, 10, OptionalLong.of(20), 2026, 0, 2026, 6, AbsenceReason.INJURY));
        assertEquals("Rounds must be at least 1", e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> new Absence(1, 10, OptionalLong.of(20), 2026, 1, 2027, 0, AbsenceReason.INJURY));
    }
    @Test void endBeforeStartSameSeason(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> new Absence(1, 10, OptionalLong.of(20), 2026, 6, 2026, 5, AbsenceReason.INJURY));
        assertEquals("Absence must not end before it starts", e.getMessage());
    }
    @Test void endBeforeStartEarlierSeason(){
        assertThrows(IllegalArgumentException.class, () -> new Absence(1, 10, OptionalLong.of(20), 2026, 2, 2025, 9, AbsenceReason.INJURY));
    }
    @Test void callUpNeedsTeam(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> new Absence(1, 10, OptionalLong.empty(), 2026, 4, 2026, 4, AbsenceReason.CALL_UP));
        assertEquals("A call-up needs the driver's own team", e.getMessage());
    }
    @Test void callUpCannotCarryOver(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> new Absence(1, 10, OptionalLong.of(20), 2026, 20, 2027, 1, AbsenceReason.CALL_UP));
        assertEquals("A call-up cannot carry over into another season", e.getMessage());
    }
    @Test void validCallUp(){
        Absence absence = new Absence(1, 10, OptionalLong.of(20), 2026, 4, 2026, 5, AbsenceReason.CALL_UP);
        assertTrue(absence.covers(2026, 5));
    }
    @Test void toStringContents(){
        assertEquals("Injury 1: driver 10, team 20, 2026 round 4 to 2026 round 6", injury().toString());
        assertEquals("Illness 2: driver 10, no team, 2026 round 4 to 2027 round 1",
            new Absence(2, 10, OptionalLong.empty(), 2026, 4, 2027, 1, AbsenceReason.ILLNESS).toString());
    }
    @Test void equalityById(){
        Absence other = new Absence(1, 99, OptionalLong.empty(), 2030, 1, 2030, 1, AbsenceReason.ILLNESS);
        assertEquals(injury(), other);
        assertEquals(injury().hashCode(), other.hashCode());
        assertNotEquals(injury(), new Absence(2, 10, OptionalLong.of(20), 2026, 4, 2026, 6, AbsenceReason.INJURY));
    }
}
