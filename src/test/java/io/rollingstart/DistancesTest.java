package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

public class DistancesTest {
    @Test void wholeKm(){
        assertEquals(5000, Distances.kmToMetres(5));
    }
    @Test void decimalKm(){
        assertEquals(5303, Distances.kmToMetres(5.303));
        assertEquals(4023, Distances.kmToMetres(4.023));
    }
    @Test void roundsHalfUp(){
        assertEquals(5304, Distances.kmToMetres(5.3035));
        assertEquals(5303, Distances.kmToMetres(5.3034));
    }
    @Test void noFloatingPointDrift(){
        // 4.35 * 1000 is 4349.999... in doubles
        assertEquals(4350, Distances.kmToMetres(4.35));
    }
    @Test void invalidInputs(){
        assertThrows(IllegalArgumentException.class, () -> Distances.kmToMetres(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> Distances.kmToMetres(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> Distances.kmToMetres(3_000_000));
    }
    @Test void formatKm(){
        assertEquals("4.5 km", Distances.formatKm(4500));
        assertEquals("5.303 km", Distances.formatKm(5303));
        assertEquals("305 km", Distances.formatKm(305_000));
        assertEquals("0.001 km", Distances.formatKm(1));
    }
    @Test void roundTrip(){
        assertEquals("5.303 km", Distances.formatKm(Distances.kmToMetres(5.303)));
    }
}
