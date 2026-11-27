package io.rollingstart;

import java.util.List;

// Offseason retirement chance: the age band's value (by age in the season just
// played), plus unsignedPerYear for each year over CareerRules.retirementRiskAge
// for a driver who had no race seat at any point that season (that part capped at
// unsignedCap), halved by signedFactor for a driver already signed for next
// season. Everyone retires at forcedAge (0 = never forced).
public record RetirementRules(List<AgeBand> ageBands, double unsignedPerYear, double unsignedCap, double signedFactor, int forcedAge) {
    public RetirementRules {
        ageBands = AgeBand.checked(ageBands, "Retirement age bands");
        for(AgeBand band : ageBands)
            if(!(band.value() >= 0 && band.value() <= 1))
                throw new IllegalArgumentException("Retirement chances must be between 0 and 1");
        if(!(unsignedPerYear >= 0) || !(unsignedCap >= 0 && unsignedCap <= 1) || !(signedFactor >= 0 && signedFactor <= 1))
            throw new IllegalArgumentException("Unsigned and signed adjustments must be between 0 and 1");
        if(forcedAge < 0)
            throw new IllegalArgumentException("Forced retirement age must not be negative");
    }

    public static RetirementRules defaults(){
        return new RetirementRules(
            List.of(new AgeBand(0, 0.0), new AgeBand(30, 0.05), new AgeBand(34, 0.15), new AgeBand(37, 0.35), new AgeBand(40, 0.60)),
            0.05, 0.50, 0.5, 45);
    }

    public double chance(int age, boolean racedLastSeason, boolean signedForNextSeason, int riskAge){
        if(forcedAge > 0 && age >= forcedAge)
            return 1.0;
        double chance = AgeBand.lookup(ageBands, age);
        if(!racedLastSeason && age > riskAge)
            chance += Math.min(unsignedCap, (age - riskAge) * unsignedPerYear);
        if(signedForNextSeason)
            chance *= signedFactor;
        return Math.min(1.0, chance);
    }
}
