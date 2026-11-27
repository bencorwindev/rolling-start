package io.rollingstart;

// A range of race rolls, inclusive, that produces a finish status.
public record RollRange(FinishStatus status, int minRoll, int maxRoll) {
    public RollRange {
        if(status == null)
            throw new IllegalArgumentException("Status must not be null");
        if(minRoll < 1)
            throw new IllegalArgumentException("Rolls start at 1");
        if(maxRoll < minRoll)
            throw new IllegalArgumentException("Maximum roll must not be below minimum roll");
    }

    public boolean contains(int roll){
        return roll >= minRoll && roll <= maxRoll;
    }
}
