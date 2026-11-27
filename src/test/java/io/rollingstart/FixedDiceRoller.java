package io.rollingstart;

import java.util.ArrayDeque;
import java.util.Deque;

// Test DiceRoller that returns preset rolls and fractions in order.
public class FixedDiceRoller implements DiceRoller {
    private final Deque<Integer> rolls = new ArrayDeque<>();
    private final Deque<Double> fractions = new ArrayDeque<>();

    public FixedDiceRoller rolls(int... values){
        for(int value : values)
            rolls.add(value);
        return this;
    }

    public FixedDiceRoller fractions(double... values){
        for(double value : values)
            fractions.add(value);
        return this;
    }

    @Override
    public int roll(int sides){
        if(rolls.isEmpty())
            throw new IllegalStateException("No preset rolls left");
        int roll = rolls.poll();
        if(roll < 1 || roll > sides)
            throw new IllegalStateException("Preset roll " + roll + " does not fit a " + sides + "-sided die");
        return roll;
    }

    @Override
    public double fraction(){
        if(fractions.isEmpty())
            throw new IllegalStateException("No preset fractions left");
        return fractions.poll();
    }

    public boolean isUsedUp(){
        return rolls.isEmpty() && fractions.isEmpty();
    }
}
