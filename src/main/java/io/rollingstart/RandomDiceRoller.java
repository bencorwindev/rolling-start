package io.rollingstart;

import java.util.random.RandomGenerator;

// DiceRoller for real play.
public class RandomDiceRoller implements DiceRoller {
    private final RandomGenerator random;

    public RandomDiceRoller(){
        this(RandomGenerator.getDefault());
    }

    // A specific generator, e.g. a seeded one when reproducing a bug
    public RandomDiceRoller(RandomGenerator random){
        if(random == null)
            throw new IllegalArgumentException("Random generator must not be null");
        this.random = random;
    }

    @Override
    public int roll(int sides){
        if(sides < 1)
            throw new IllegalArgumentException("A die needs at least 1 side");
        return random.nextInt(sides) + 1;
    }

    @Override
    public double fraction(){
        return random.nextDouble();
    }
}
