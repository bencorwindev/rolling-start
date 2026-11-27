package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalLong;

import org.junit.jupiter.api.Test;

public class LineupTest {
    private static Lineup full(){
        return new Lineup(1, 2026, 3, 20, List.of(OptionalLong.of(10), OptionalLong.of(11)));
    }
    private static Lineup oneEmpty(){
        return new Lineup(2, 2026, 3, 20, List.of(OptionalLong.of(10), OptionalLong.empty()));
    }

    @Test void validInputs(){
        Lineup lineup = full();
        assertEquals(2026, lineup.getSeason());
        assertEquals(3, lineup.getRound());
        assertEquals(20, lineup.getTeamId());
        assertEquals(2, lineup.seatCount());
        assertEquals(List.of(10L, 11L), lineup.drivers());
        assertEquals(0, lineup.emptySeatCount());
    }
    @Test void emptySeat(){
        Lineup lineup = oneEmpty();
        assertEquals(2, lineup.seatCount());
        assertEquals(List.of(10L), lineup.drivers());
        assertEquals(1, lineup.emptySeatCount());
    }
    @Test void allSeatsEmpty(){
        Lineup lineup = new Lineup(1, 2026, 3, 20, List.of(OptionalLong.empty(), OptionalLong.empty()));
        assertEquals(List.of(), lineup.drivers());
        assertEquals(2, lineup.emptySeatCount());
    }
    @Test void carOrderKept(){
        Lineup lineup = new Lineup(1, 2026, 3, 20, List.of(OptionalLong.empty(), OptionalLong.of(11), OptionalLong.of(10)));
        assertEquals(List.of(11L, 10L), lineup.drivers());
        assertTrue(lineup.getSeats().get(0).isEmpty());
    }
    @Test void contains(){
        assertTrue(full().contains(11));
        assertFalse(full().contains(12));
    }
    @Test void roundZero(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> new Lineup(1, 2026, 0, 20, List.of(OptionalLong.of(10))));
        assertEquals("Round must be at least 1", e.getMessage());
    }
    @Test void noSeats(){
        assertThrows(IllegalArgumentException.class, () -> new Lineup(1, 2026, 3, 20, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Lineup(1, 2026, 3, 20, null));
    }
    @Test void nullSeat(){
        assertThrows(IllegalArgumentException.class, () -> new Lineup(1, 2026, 3, 20, Arrays.asList(OptionalLong.of(10), null)));
    }
    @Test void duplicateDriver(){
        Exception e = assertThrows(IllegalArgumentException.class, () ->
            new Lineup(1, 2026, 3, 20, List.of(OptionalLong.of(10), OptionalLong.of(10))));
        assertEquals("Driver 10 is in more than one seat", e.getMessage());
    }
    @Test void seatsCopiedAndUnmodifiable(){
        List<OptionalLong> seats = new ArrayList<>(List.of(OptionalLong.of(10), OptionalLong.of(11)));
        Lineup lineup = new Lineup(1, 2026, 3, 20, seats);
        seats.set(0, OptionalLong.empty());
        assertEquals(List.of(10L, 11L), lineup.drivers());
        assertThrows(UnsupportedOperationException.class, () -> lineup.getSeats().set(0, OptionalLong.empty()));
        assertThrows(UnsupportedOperationException.class, () -> lineup.drivers().add(5L));
    }
    @Test void toStringContents(){
        assertEquals("Lineup 2: team 20, 2026 round 3 [10, empty]", oneEmpty().toString());
    }
    @Test void equalityById(){
        Lineup other = new Lineup(1, 2030, 9, 99, List.of(OptionalLong.empty()));
        assertEquals(full(), other);
        assertEquals(full().hashCode(), other.hashCode());
        assertNotEquals(full(), oneEmpty());
    }
}
