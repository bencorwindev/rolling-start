package io.rollingstart;

// The single source of randomness. Engines never create their own Random, so
// tests can supply fixed rolls. Every roll that affects a stored result is
// stored with it (there is no world seed).
public interface DiceRoller {
    // A die roll from 1 to sides, inclusive
    int roll(int sides);

    // A number from 0 (inclusive) to 1 (exclusive), for chances, randomness factors and noise
    double fraction();

    // True with the given probability (0 to 1)
    default boolean chance(double probability){
        if(probability < 0 || probability > 1)
            throw new IllegalArgumentException("Probability must be between 0 and 1");
        return fraction() < probability;
    }

    // A value from min (inclusive) to max (exclusive), e.g. a 0.85-1.15 valuation factor
    default double between(double min, double max){
        if(max < min)
            throw new IllegalArgumentException("Maximum must not be below minimum");
        return min + fraction() * (max - min);
    }

    // Random draw among count tied items: an index from 0 to count - 1
    default int draw(int count){
        if(count < 1)
            throw new IllegalArgumentException("Count must be at least 1");
        return roll(count) - 1;
    }
}
