package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;


public class PyramidTest {
    @Test void validInputs(){
        Pyramid formulaSeries = new Pyramid(1, "Formula Series", 1.0);
        assertEquals("Formula Series", formulaSeries.getName());
        assertEquals(1.0, formulaSeries.getPrestige());
    }
    @Test void invalidName(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "", 1.0);
        });
        assertEquals("Name must not be empty", exception.getMessage());
    }
    @Test void invalidPrestigeLow(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", 0.0);
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage()); 
    }
    @Test void invalidPrestigeHigh(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", 1.5);
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage());
    }
    @Test void invalidPrestigeNegative(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", -0.5);
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage());
    }
    @Test void validPrestigeBoundaryLow(){
        Pyramid formulaSeries = new Pyramid(1, "Formula Series", 0.01);
        assertEquals(0.01, formulaSeries.getPrestige());
    }
    @Test void validPrestigeBoundaryHigh(){
        Pyramid formulaSeries = new Pyramid(1, "Formula Series", 1.0);
        assertEquals(1.0, formulaSeries.getPrestige());
    }
    @Test void invalidPrestigeRoundingLow(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", 0.004);
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage());
    }
    @Test void invalidPrestigeRoundingHigh(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            Pyramid formulaSeries = new Pyramid(1, "Formula Series", 1.006);
        });
        assertEquals("Prestige must be a value between 0.01 and 1, inclusive", exception.getMessage());
    }
    @Test void validPrestigeRoundingNonBoundary(){
        Pyramid formulaSeries = new Pyramid(1, "Formula Series", 0.555);
        assertEquals(0.56, formulaSeries.getPrestige());
    }
    @Test void equalsAndHashCodeButDifferentName(){
        Pyramid formulaSeries1 = new Pyramid(1, "Formula Series", 0.555);
        Pyramid formulaSeries2 = new Pyramid(1, "Formula Series 2", 0.555);
        assertEquals(formulaSeries1, formulaSeries2);
        assertEquals(formulaSeries1.hashCode(), formulaSeries2.hashCode());
    }
    @Test void notEqualPyramid(){
        Pyramid formulaSeries1 = new Pyramid(1, "Formula Series", 0.555);
        Pyramid formulaSeries2 = new Pyramid(2, "Formula Series 2", 0.555);
        assertEquals(false, formulaSeries1.equals(formulaSeries2));
    }
    @Test void toStringContents(){
        assertEquals("Formula Series (ID: 1, Prestige: 1.0)", new Pyramid(1, "Formula Series", 1.0).toString());
    }
}
