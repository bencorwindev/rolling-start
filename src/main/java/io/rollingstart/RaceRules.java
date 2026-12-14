package io.rollingstart;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

// Qualifying and race rolls. Every driver rolls dieSides in qualifying and again
// in the race. A qualifying roll at or below dnqMaxRoll is a DNQ (0 disables DNQs).
// The pole sitter's race score gets gridBonusMaxPercent, falling in equal steps
// to 0 for the last starter. raceRolls, ordered by roll, must cover 1 to dieSides
// exactly once each.
//
// The DNF ranges are set for a race of dnfReferenceKm. Longer races widen them and
// shorter ones narrow them, by the square root of distance ÷ dnfReferenceKm (twice
// the distance, about 1.4 times the DNFs), never past maxDnfRolls in all; finishing
// gives way. A reference of 0 turns the scaling off.
//
// 1.3.1: scores are (rollBase + roll) × the car's rating, so luck counts for less
// against pace (Ben: closer to reality, with room for upsets). At 300 a finishing roll
// swings a score by about 1.3× (311 to 400) instead of 9× (11 to 100); the roll alone
// still decides DNQs and the finishing status. 0 is the old formula.
public record RaceRules(int dieSides, int dnqMaxRoll, double gridBonusMaxPercent, List<RollRange> raceRolls, double dnfReferenceKm, int maxDnfRolls, int rollBase) {
    public RaceRules(int dieSides, int dnqMaxRoll, double gridBonusMaxPercent, List<RollRange> raceRolls){
        this(dieSides, dnqMaxRoll, gridBonusMaxPercent, raceRolls, 300, 25);
    }

    public RaceRules(int dieSides, int dnqMaxRoll, double gridBonusMaxPercent, List<RollRange> raceRolls, double dnfReferenceKm, int maxDnfRolls){
        this(dieSides, dnqMaxRoll, gridBonusMaxPercent, raceRolls, dnfReferenceKm, maxDnfRolls, 0);
    }

    // What a roll counts for in a score
    public int scoreRoll(int roll){
        return rollBase + roll;
    }

    public RaceRules {
        if(rollBase < 0)
            throw new IllegalArgumentException("Roll base must not be negative");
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
        if(!(dnfReferenceKm >= 0))
            throw new IllegalArgumentException("DNF reference distance must not be negative");
        if(maxDnfRolls < 0)
            throw new IllegalArgumentException("Maximum DNF rolls must not be negative");
    }

    // d100: 1 DNS, 2 DSQ, 3-6 DNF not classified, 7-10 DNF classified, 11-100 finish;
    // qualifying 1 is a DNQ; 10% grid bonus on pole
    public static RaceRules defaults(){
        return new RaceRules(100, 1, 10.0, List.of(
            new RollRange(FinishStatus.DNS, 1, 1),
            new RollRange(FinishStatus.DSQ, 2, 2),
            new RollRange(FinishStatus.DNF_NOT_CLASSIFIED, 3, 6),
            new RollRange(FinishStatus.DNF_CLASSIFIED, 7, 10),
            new RollRange(FinishStatus.FINISHED, 11, 100)), 300, 25, 300);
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

    // In a race with stages, each stage after the first (and the run to the finish) starts
    // from the previous stage's order, with the grid bonus scaled up by the square root of
    // total laps ÷ laps remaining: less distance to make up makes track position worth more
    public double stageBonusPercent(int position, int classified, int totalLaps, int lapsRemaining){
        if(totalLaps < 1 || lapsRemaining < 1 || lapsRemaining > totalLaps)
            throw new IllegalArgumentException("Laps remaining must be from 1 to the race distance");
        return Math.round(gridBonusPercent(position, classified) * Math.sqrt((double) totalLaps / lapsRemaining) * 100.0) / 100.0;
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

    // The status a race roll gives in a race of the given distance (DNF ranges scaled)
    public FinishStatus statusFor(int raceRoll, double distanceKm){
        return statusFor(raceRoll, distanceKm, 1);
    }

    // 2.0: with the car's own DNF odds (1 for an average car)
    public FinishStatus statusFor(int raceRoll, double distanceKm, double breakdownFactor){
        checkRoll(raceRoll);
        for(RollRange range : rollsFor(distanceKm, breakdownFactor))
            if(range.contains(raceRoll))
                return range.status();
        throw new IllegalStateException("Roll " + raceRoll + " is not covered");
    }

    // The race roll ranges for a race of the given distance
    public List<RollRange> rollsFor(double distanceKm){
        return rollsFor(distanceKm, 1);
    }

    public List<RollRange> rollsFor(double distanceKm, double breakdownFactor){
        if(!(breakdownFactor > 0))
            throw new IllegalArgumentException("Breakdown factor must be positive");
        if(!(distanceKm > 0))
            throw new IllegalArgumentException("Distance must be positive");
        int baseDnf = 0, baseUnclassified = 0, finishing = 0;
        for(RollRange range : raceRolls){
            int width = range.maxRoll() - range.minRoll() + 1;
            if(range.status() == FinishStatus.DNF_CLASSIFIED || range.status() == FinishStatus.DNF_NOT_CLASSIFIED)
                baseDnf += width;
            if(range.status() == FinishStatus.DNF_NOT_CLASSIFIED)
                baseUnclassified = width;
            if(range.status() == FinishStatus.FINISHED)
                finishing = width;
        }
        if(baseDnf == 0 || (dnfReferenceKm == 0 && breakdownFactor == 1))
            return raceRolls;
        double distance = dnfReferenceKm == 0 ? 1 : Math.sqrt(distanceKm / dnfReferenceKm);
        long scaled = Math.round(baseDnf * distance * breakdownFactor);
        int dnf = (int) Math.max(1, Math.min(scaled, Math.min(Math.max(maxDnfRolls, 1), baseDnf + finishing - 1)));
        int unclassified = (int) Math.round((double) dnf * baseUnclassified / baseDnf);
        List<RollRange> scaledRolls = new java.util.ArrayList<>();
        int next = 1;
        for(RollRange range : raceRolls){
            int width = switch(range.status()){
                case DNF_NOT_CLASSIFIED -> unclassified;
                case DNF_CLASSIFIED -> dnf - unclassified;
                case FINISHED -> finishing + baseDnf - dnf;
                default -> range.maxRoll() - range.minRoll() + 1;
            };
            if(width > 0)
                scaledRolls.add(new RollRange(range.status(), next, next + width - 1));
            next += width;
        }
        return List.copyOf(scaledRolls);
    }

    public boolean isValidRoll(int roll){
        return roll >= 1 && roll <= dieSides;
    }

    private void checkRoll(int roll){
        if(!isValidRoll(roll))
            throw new IllegalArgumentException("Roll must be between 1 and " + dieSides);
    }
}
