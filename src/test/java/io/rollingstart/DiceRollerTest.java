package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

public class DiceRollerTest {
    @Test void randomRollsStayOnTheDie(){
        DiceRoller dice = new RandomDiceRoller(new Random(42));
        boolean sawOne = false, sawHundred = false;
        for(int i = 0; i < 20_000; i++){
            int roll = dice.roll(100);
            assertTrue(roll >= 1 && roll <= 100);
            sawOne |= roll == 1;
            sawHundred |= roll == 100;
        }
        assertTrue(sawOne && sawHundred);
    }
    @Test void randomFractionInRange(){
        DiceRoller dice = new RandomDiceRoller(new Random(7));
        for(int i = 0; i < 1000; i++){
            double f = dice.fraction();
            assertTrue(f >= 0 && f < 1);
        }
    }
    @Test void seededIsReproducible(){
        DiceRoller a = new RandomDiceRoller(new Random(3));
        DiceRoller b = new RandomDiceRoller(new Random(3));
        for(int i = 0; i < 50; i++)
            assertEquals(a.roll(100), b.roll(100));
    }
    @Test void invalidInputs(){
        assertThrows(IllegalArgumentException.class, () -> new RandomDiceRoller(null));
        assertThrows(IllegalArgumentException.class, () -> new RandomDiceRoller().roll(0));
    }
    @Test void chance(){
        DiceRoller dice = new FixedDiceRoller().fractions(0.19, 0.20);
        assertTrue(dice.chance(0.20));
        assertFalse(dice.chance(0.20));
        assertThrows(IllegalArgumentException.class, () -> dice.chance(1.5));
    }
    @Test void between(){
        DiceRoller dice = new FixedDiceRoller().fractions(0.0, 0.5);
        assertEquals(0.85, dice.between(0.85, 1.15), 1e-9);
        assertEquals(1.0, dice.between(0.85, 1.15), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> dice.between(2, 1));
    }
    @Test void draw(){
        DiceRoller dice = new FixedDiceRoller().rolls(1, 3);
        assertEquals(0, dice.draw(3));
        assertEquals(2, dice.draw(3));
        assertThrows(IllegalArgumentException.class, () -> dice.draw(0));
    }
    @Test void fixedRollerGuards(){
        FixedDiceRoller dice = new FixedDiceRoller().rolls(101);
        assertThrows(IllegalStateException.class, () -> dice.roll(100));
        assertTrue(dice.isUsedUp());
        assertThrows(IllegalStateException.class, () -> dice.roll(100));
        assertThrows(IllegalStateException.class, dice::fraction);
    }
}
