package io.rollingstart;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

// Qualifying and race rolls. Every driver rolls dieSides in qualifying and again
// in the race. A qualifying roll at or below dnqMaxRoll is a DNQ (0 disables DNQs).
// The pole sitter's race score gets gridBonusMaxPercent, falling in equal steps
// to 0 for the last starter. raceRolls, ordered by roll, must cover 1 to dieSides
// exactly once each.
public record RaceRules(int dieSides, int dnqMaxRoll, double gridBonusMaxPercent, List<RollRange> raceRolls) {
    public RaceRules {
        if(dieSides < 2)
            throw new IllegalArgumentException("Die must have at least 2 sides");
        if(dnqMaxRoll < 0 || dnqMaxRoll >= dieSides)
            throw new IllegalArgumentException("DNQ roll must be from 0 to one below the die size");
        if(!(gridBonusMaxPercent >= 0))
            throw new IllegalArgumentException("Grid bonus must not be negative");
        if(raceRolls == null || raceRolls.isEmpty())
            throw new IllegalArgumentException("Race roll ranges must not be empty");
        Set<FinishStatus> seen = EnumSet.noneOf(FinishStatus.class);
        int next = 1;
        for(RollRange range : raceRolls){
            if(range == null)
                throw new IllegalArgumentException("Race roll ranges cannot contain null values");
            if(range.status() == FinishStatus.DNQ)
                throw new IllegalArgumentException("DNQ comes from qualifying, not the race roll");
            if(!seen.add(range.status()))
                throw new IllegalArgumentException(range.status().getDisplayName() + " has more than one roll range");
            if(range.minRoll() != next)
                throw new IllegalArgumentException("Race roll ranges must be in order with no gaps or overlaps");
            next = range.maxRoll() + 1;
        }
        if(next != dieSides + 1)
            throw new IllegalArgumentException("Race roll ranges must end at the die size");
        if(!seen.contains(FinishStatus.FINISHED))
            throw new IllegalArgumentException("Race roll ranges must include finishing");
        raceRolls = List.copyOf(raceRolls);
    }

    // d100: 1 DNS, 2 DSQ, 3-6 DNF not classified, 7-10 DNF classified, 11-100 finish;
    // qualifying 1 is a DNQ; 10% grid bonus on pole
    public static RaceRules defaults(){
        return new RaceRules(100, 1, 10.0, List.of(
            new RollRange(FinishStatus.DNS, 1, 1),
            new RollRange(FinishStatus.DSQ, 2, 2),
            new RollRange(FinishStatus.DNF_NOT_CLASSIFIED, 3, 6),
            new RollRange(FinishStatus.DNF_CLASSIFIED, 7, 10),
            new RollRange(FinishStatus.FINISHED, 11, 100)));
    }

    // Grid bonus for a grid position among `starters` qualifiers: the maximum on
    // pole, falling in equal steps to 0 for the last starter, rounded to 2 decimals
    public double gridBonusPercent(int gridPosition, int starters){
        if(starters < 1 || gridPosition < 1 || gridPosition > starters)
            throw new IllegalArgumentException("Grid position must be between 1 and the number of starters");
        if(starters == 1)
            return 0;
        return Math.round(gridBonusMaxPercent * (starters - gridPosition) / (starters - 1) * 100.0) / 100.0;
    }

    public boolean isDnq(int qualifyingRoll){
        checkRoll(qualifyingRoll);
        return qualifyingRoll <= dnqMaxRoll;
    }

    public FinishStatus statusFor(int raceRoll){
        checkRoll(raceRoll);
        for(RollRange range : raceRolls)
            if(range.contains(raceRoll))
                return range.status();
        throw new IllegalStateException("Roll " + raceRoll + " is not covered");   // unreachable: ranges cover 1 to dieSides
    }

    public boolean isValidRoll(int roll){
        return roll >= 1 && roll <= dieSides;
    }

    private void checkRoll(int roll){
        if(!isValidRoll(roll))
            throw new IllegalArgumentException("Roll must be between 1 and " + dieSides);
    }
}
