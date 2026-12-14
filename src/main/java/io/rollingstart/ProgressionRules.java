package io.rollingstart;

import java.util.List;

// Offseason rating changes.
//
// Drivers: change = the age band's value (by age in the season just played)
//   + academy and reserve bonuses + resultsPerPlace for each championship place
//   above expected (minus for each below, capped at resultsCap either way)
//   + a random amount within randomRange either way. Prodigies use the bands
//   prodigyAgeShift years later and their gains are multiplied by prodigyGainFactor.
//   Potential is not stored: it is the gain the bands still promise before peak.
// Car parts and powertrains (2.0): each moves teamReversionShare of the way toward
//   teamCenter, plus a random amount either way, sized so a whole car's rating spreads as
//   it would drifting by up to teamRandomRange (CarRules.partRange).
// Specialties (drivers, and a new team's first car): each adjustment is drawn with
//   specialtyWeights for 0, ±0.1, ±0.2 and ±0.3, rejecting combinations that
//   would push the road adjustment past ±0.3.
public record ProgressionRules(
        List<AgeBand> driverAgeBands,
        double prodigyGainFactor,
        int prodigyAgeShift,
        double academyBonus,
        double reserveBonus,
        double resultsPerPlace,
        double resultsCap,
        double randomRange,
        double teamCenter,
        double teamReversionShare,
        double teamRandomRange,
        List<Integer> specialtyWeights) {

    public ProgressionRules {
        driverAgeBands = AgeBand.checked(driverAgeBands, "Driver age bands");
        if(!(prodigyGainFactor >= 1))
            throw new IllegalArgumentException("Prodigy gain factor must be at least 1");
        if(prodigyAgeShift < 0)
            throw new IllegalArgumentException("Prodigy age shift must not be negative");
        if(!(academyBonus >= 0 && reserveBonus >= 0 && resultsPerPlace >= 0 && resultsCap >= 0 && randomRange >= 0 && teamRandomRange >= 0))
            throw new IllegalArgumentException("Bonuses and ranges must not be negative");
        if(!(teamCenter >= 0.5 && teamCenter <= 2.5))
            throw new IllegalArgumentException("Team center must be between 0.5 and 2.5");
        if(!(teamReversionShare >= 0 && teamReversionShare <= 1))
            throw new IllegalArgumentException("Team reversion must be between 0 and 1");
        if(specialtyWeights == null || specialtyWeights.size() != 4 || specialtyWeights.stream().anyMatch(w -> w == null || w < 0) || specialtyWeights.get(0) < 1)
            throw new IllegalArgumentException("Specialty weights need four non-negative values for 0, 0.1, 0.2 and 0.3, with 0 weighted at least 1");
        specialtyWeights = List.copyOf(specialtyWeights);
    }

    public static ProgressionRules defaults(){
        return new ProgressionRules(
            List.of(new AgeBand(0, 0.10), new AgeBand(23, 0.06), new AgeBand(26, 0.02), new AgeBand(29, 0.0), new AgeBand(32, -0.04), new AgeBand(35, -0.08)),
            1.5, 2, 0.02, 0.01, 0.01, 0.05, 0.10,
            1.5, 0.10, 0.20,   // 1.3.1: teamReversionShare 0.10 (was 0.25) and teamRandomRange 0.20 (was 0.15): wider, longer-lasting gaps between teams
            List.of(4, 3, 2, 1));
    }

    // The age part of a driver's change
    public double ageChange(int age, boolean prodigy){
        if(!prodigy)
            return AgeBand.lookup(driverAgeBands, age);
        double change = AgeBand.lookup(driverAgeBands, age - prodigyAgeShift);
        return change > 0 ? change * prodigyGainFactor : change;
    }

    // Potential: the rating gain the age bands still promise before peak (zero once
    // past it), from this age onward; used for contract lengths and valuations
    public double potential(int age, boolean prodigy){
        double total = 0;
        for(int future = age; future < age + 40; future++){
            double change = ageChange(future, prodigy);
            if(change <= 0)
                break;
            total += change;
        }
        return Math.round(total * 1000.0) / 1000.0;
    }

    // Results part: places above expected (positive) or below (negative), capped
    public double resultsChange(int placesAboveExpected){
        return Math.max(-resultsCap, Math.min(resultsCap, placesAboveExpected * resultsPerPlace));
    }
}
