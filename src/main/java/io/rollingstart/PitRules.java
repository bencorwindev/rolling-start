package io.rollingstart;

import java.util.List;

// 2.0: races with pit stops (a series setting). Times lost are shares of the race time.
//
// New tyre suppliers: the middle type lasts newTyreLifeShare of the series' usual race, within
//   newTyreMinKm and newTyreMaxKm, so most races need one to three stops.
// Wear: a tyre at age x (1 = its life) laps wearAtLife × x² slower, and cliff × (x - 1) more past
//   its life. A chassis one point above average wears tyres chassisWear less.
// Stops: laneSeconds in the pit lane plus the work, crewSeconds for an average crew, crewStep
//   less for each point better, varied by stopVariation either way. A stop goes wrong with
//   slowStopChance (halved for each point better) and costs slowStopMin to Max seconds more.
// Strategy: an engineer judges each plan within planNoise of what it costs, less the better
//   they are (none at a skill of 3), and stops within stopSpread of the ideal lap.
// Suppliers: a series takes one already supplying another series with sharedSupplierChance. A new
//   one has 1 to 7 slicks, weighted by newSupplierSlicks (the first for one slick).
// No car stops more than maxStops times; tyres last longer in a race that would need it.
public record PitRules(
        double newTyreLifeShare,
        double newTyreMinKm,
        double newTyreMaxKm,
        double wearAtLife,
        double cliff,
        double chassisWear,
        double laneSeconds,
        double crewSeconds,
        double crewStep,
        double stopVariation,
        double slowStopChance,
        double slowStopMin,
        double slowStopMax,
        double planNoise,
        double stopSpread,
        int maxStops,
        double sharedSupplierChance,
        List<Integer> newSupplierSlicks) {

    public PitRules {
        if(!(newTyreLifeShare > 0 && newTyreMinKm > 0 && newTyreMaxKm >= newTyreMinKm))
            throw new IllegalArgumentException("New tyres need a positive life");
        if(!(wearAtLife >= 0 && cliff >= 0 && chassisWear >= 0 && chassisWear < 0.6))
            throw new IllegalArgumentException("Wear must not be negative");
        if(!(laneSeconds >= 0 && crewStep >= 0 && stopVariation >= 0 && crewSeconds - 1.5 * crewStep - stopVariation > 0))
            throw new IllegalArgumentException("Even the best pit stop takes some time");
        if(!(slowStopChance >= 0 && slowStopChance <= 0.35 && slowStopMin >= 0 && slowStopMax >= slowStopMin))
            throw new IllegalArgumentException("Slow stops need a chance up to 0.35 and a range of seconds");
        if(!(planNoise >= 0 && stopSpread >= 0 && stopSpread < 0.5) || maxStops < 1)
            throw new IllegalArgumentException("Strategy values are out of range");
        if(!(sharedSupplierChance >= 0 && sharedSupplierChance <= 1))
            throw new IllegalArgumentException("The chance to share a supplier must be from 0 to 1");
        if(newSupplierSlicks == null || newSupplierSlicks.size() != TyreSupply.MAX_SLICKS || newSupplierSlicks.stream().anyMatch(w -> w == null || w < 0)
                || newSupplierSlicks.stream().allMatch(w -> w == 0))
            throw new IllegalArgumentException("Every number of slicks needs a weight");
        newSupplierSlicks = List.copyOf(newSupplierSlicks);
    }

    public static PitRules defaults(){
        return new PitRules(0.4, 40, 220, 0.015, 0.05, 0.1, 20, 5.0, 2.0, 0.6, 0.06, 4, 20, 0.003, 0.1, 15, 0.5, List.of(1, 2, 4, 3, 2, 2, 1));
    }

    // How fast a car wears its tyres (1 = average, less is better), to the thousandth
    public double tyreWear(double chassis, double center){
        return Math.round((1 - chassisWear * (chassis - center)) * 1000.0) / 1000.0;
    }

    public double stopSeconds(double crew, double center){
        return laneSeconds + crewSeconds - crewStep * (crew - center);
    }

    public double slowStopChance(double crew, double center){
        return Math.min(1, slowStopChance * Math.pow(2, center - crew));
    }
}
