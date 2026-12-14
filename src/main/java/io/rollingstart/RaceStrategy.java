package io.rollingstart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// 2.0: what tyres and pit stops cost in one race, worked out the same way by the simulator
// and by World's check of its result.
//
// A car's loss is the share of the race time its worn tyres and stops cost it. The reference
// is the cheapest plan for an average car and crew. Race gaps turn a share of score into
// TimingRules.gapFactor of the race time, so the race score is multiplied by
// 1 - (loss - reference) / gapFactor: a second lost in the pits is a second lost on track.
public final class RaceStrategy {
    // A plan: how many stints on each type. Laps go in proportion to each type's life.
    public record Plan(int[] stintsOn, double loss) {
        public int stints(){
            int n = 0;
            for(int count : stintsOn)
                n += count;
            return n;
        }
    }

    private static final int PLANS_KEPT = 10;
    private static final int MORE_STOPS = 6;   // than the fewest the longest-lived type allows

    private final PitRules rules;
    private final List<TyreSupply.TyreType> types;
    private final int slicks;   // the first ones; plans for a dry race use only these
    private final boolean twoTypes;   // the series asks for two kinds of slick, and there's a lap for each
    private final int totalLaps;
    private final double lapKm;
    private final double raceSeconds;
    private final double gapFactor;
    private final double center;
    private final double lifeScale;
    private final List<Plan> plans;

    public RaceStrategy(PitRules rules, TyreSupply tyres, int totalLaps, double lapKm, double lapMillis, double gapFactor, double center){
        this.rules = rules;
        this.types = tyres.types();
        this.slicks = (int) types.stream().filter(t -> t.wetness() == 0).count();
        this.twoTypes = tyres.twoTypes() && totalLaps > 1;
        this.totalLaps = totalLaps;
        this.lapKm = lapKm;
        this.raceSeconds = totalLaps * lapMillis / 1000.0;
        this.gapFactor = Math.max(0.01, gapFactor);
        this.center = center;
        double km = totalLaps * lapKm, longest = types.stream().filter(t -> t.wetness() == 0).mapToDouble(TyreSupply.TyreType::lifeKm).max().getAsDouble();
        this.lifeScale = Math.max(1, km / (rules.maxStops() * longest));   // leaves one stint of slack
        int fewest = Math.max(twoTypes ? 1 : 0, (int) Math.ceil(km / (longest * lifeScale * 1.2)) - 1);
        List<Plan> all = new ArrayList<>();
        for(int stops = fewest; stops <= Math.min(fewest + MORE_STOPS, rules.maxStops()); stops++)
            if(stops + 1 <= totalLaps)
                addPlans(all, stops + 1);
        all.sort(Comparator.comparingDouble(Plan::loss));
        this.plans = List.copyOf(all.subList(0, Math.min(PLANS_KEPT, all.size())));
    }

    // Every way to split the stints between one or two types. A third never gains much, and all
    // the ways to mix seven types would take far too long.
    private void addPlans(List<Plan> all, int stints){
        for(int a = 0; a < slicks; a++){
            if(!twoTypes)
                addPlan(all, a, stints, a, 0);
            for(int b = a + 1; b < slicks; b++)
                if(!twoTypes || types.get(a).kind() != types.get(b).kind())
                    for(int n = 1; n < stints; n++)
                        addPlan(all, a, n, b, stints - n);
        }
    }
    private void addPlan(List<Plan> all, int a, int stintsOnA, int b, int stintsOnB){
        int[] counts = new int[slicks];
        counts[a] += stintsOnA;
        counts[b] += stintsOnB;
        all.add(new Plan(counts, planLoss(counts, 1, rules.stopSeconds(center, center))));
    }

    // The cheapest plans for an average car, best first
    public List<Plan> plans(){
        return plans;
    }

    // What a plan would cost this car with stops of this length
    public double planLoss(int[] stintsOn, double wear, double stopSeconds){
        double life = 0, pace = 0;
        int stints = 0;
        for(int t = 0; t < stintsOn.length; t++){
            life += stintsOn[t] * types.get(t).lifeKm() * lifeScale;
            stints += stintsOn[t];
        }
        for(int t = 0; t < stintsOn.length; t++)
            pace += stintsOn[t] * types.get(t).lifeKm() * lifeScale / life * types.get(t).paceLoss();
        return pace + averageWear(totalLaps * lapKm * wear / life) + (stints - 1) * stopSeconds / raceSeconds;
    }

    // Average lap time lost over a stint that ends at age x
    private double averageWear(double x){
        return rules.wearAtLife() * x * x / 3 + (x > 1 ? rules.cliff() * (x - 1) * (x - 1) / (2 * x) : 0);
    }

    public int wetness(int tyre){
        return types.get(tyre).wetness();
    }

    // The share of the race time one more lap on a tyre this many laps old costs
    public double lapLoss(int tyre, int age, double wear){
        return (wornLaps(tyre, age + 1, wear) - wornLaps(tyre, age, wear)) / totalLaps;
    }
    private double wornLaps(int tyre, int laps, double wear){
        TyreSupply.TyreType type = types.get(tyre);
        return (type.paceLoss() + averageWear(laps * lapKm * wear / (type.lifeKm() * lifeScale))) * laps;
    }
    public double stopLoss(int stopMillis){
        return stopMillis / 1000.0 / raceSeconds;
    }
    public double lapSeconds(){
        return raceSeconds / totalLaps;
    }

    // What a car has used so far towards the two-tyre rule: null once it's free of it
    public java.util.Set<TyreSupply.Kind> startOfRule(){
        return twoTypes ? java.util.EnumSet.noneOf(TyreSupply.Kind.class) : null;
    }
    public java.util.Set<TyreSupply.Kind> ruleAfter(java.util.Set<TyreSupply.Kind> used, int tyre){
        if(used == null || types.get(tyre).wetness() > 0)
            return null;
        java.util.Set<TyreSupply.Kind> now = java.util.EnumSet.of(types.get(tyre).kind());
        now.addAll(used);
        return now.size() > 1 ? null : now;
    }

    // As choose below, for a car that still has to use another kind of slick. Either it takes one
    // now, or it runs some stints on one tyre and the rest on another kind.
    public Choice choose(int lapsLeft, int wetness, double wear, double stopSeconds, java.util.function.IntToDoubleFunction misjudged, java.util.Set<TyreSupply.Kind> used){
        if(used == null || wetness > 0)
            return choose(lapsLeft, wetness, wear, stopSeconds, misjudged);
        Choice best = null;
        for(int t = 0; t < slicks; t++){
            double error = misjudged.applyAsDouble(t) * lapsLeft / totalLaps;
            if(ruleAfter(used, t) == null)
                for(int stints = 1; stints <= Math.min(lapsLeft, rules.maxStops() + 1); stints++){
                    int laps = (lapsLeft + stints - 1) / stints;
                    double cost = wornLaps(t, laps, wear) / laps * lapsLeft / totalLaps + (stints - 1) * stopSeconds / raceSeconds + error;
                    if(best == null || cost < best.cost())
                        best = new Choice(t, laps, cost);
                }
            for(int u = 0; u < slicks; u++){
                if(types.get(u).kind() == types.get(t).kind())
                    continue;
                double life = types.get(t).lifeKm(), other = types.get(u).lifeKm(), otherError = misjudged.applyAsDouble(u) * lapsLeft / totalLaps;
                for(int stints = 2; stints <= Math.min(lapsLeft, rules.maxStops() + 1); stints++)
                    for(int n = 1; n < stints; n++){
                        double share = n * life / (n * life + (stints - n) * other);   // of the laps left, on the first tyre
                        int laps = Math.max(1, Math.min(lapsLeft - 1, (int) Math.round(lapsLeft * share / n))), then = Math.max(1, (int) Math.round(lapsLeft * (1 - share) / (stints - n)));
                        double cost = (wornLaps(t, laps, wear) / laps * share + wornLaps(u, then, wear) / then * (1 - share)) * lapsLeft / totalLaps
                            + (stints - 1) * stopSeconds / raceSeconds + error * share + otherError * (1 - share);
                        if(best == null || cost < best.cost())
                            best = new Choice(t, laps, cost);
                    }
            }
        }
        return best != null ? best : choose(lapsLeft, wetness, wear, stopSeconds, misjudged);
    }

    // The tyre to take now and how many laps to run it, with this many laps left on a track this
    // wet: the cheapest way home by this engineer's estimate (misjudged: how wrong
    // they are about each tyre, in shares of the race time). A supplier without the right tyres leaves the slicks.
    public record Choice(int tyre, int laps, double cost) {}

    public Choice choose(int lapsLeft, int wetness, double wear, double stopSeconds, java.util.function.IntToDoubleFunction misjudged){
        boolean has = types.stream().anyMatch(t -> t.wetness() == wetness);
        Choice best = null;
        double bestCost = 0;
        for(int t = 0; t < types.size(); t++){
            if(types.get(t).wetness() != (has ? wetness : 0))
                continue;
            double error = misjudged.applyAsDouble(t) * lapsLeft / totalLaps;
            for(int stints = 1; stints <= Math.min(lapsLeft, rules.maxStops() + 1); stints++){
                int laps = (lapsLeft + stints - 1) / stints;
                double cost = wornLaps(t, laps, wear) / laps * lapsLeft / totalLaps + (stints - 1) * stopSeconds / raceSeconds + error;
                if(best == null || cost < bestCost){
                    best = new Choice(t, laps, cost);
                    bestCost = cost;
                }
            }
        }
        return best;
    }

    // Whether a stop now that costs this many seconds beats running these tyres (this many laps old)
    // to their planned stop, or to the flag
    public boolean betterNow(int tyre, int age, int untilDue, int lapsLeft, int wetness, double wear, double stopSeconds, double usualStop, java.util.Set<TyreSupply.Kind> used){
        int more = Math.min(untilDue, lapsLeft);
        double now = stopSeconds / raceSeconds + choose(lapsLeft, wetness, wear, usualStop, t -> 0, used).cost();
        double later = (wornLaps(tyre, age + more, wear) - wornLaps(tyre, age, wear)) / totalLaps
            + (more == lapsLeft ? 0 : usualStop / raceSeconds + choose(lapsLeft - more, wetness, wear, usualStop, t -> 0, used).cost());
        return now < later;
    }

    public double idealShare(int tyre, int[] stintsOn){
        double life = 0;
        for(int t = 0; t < stintsOn.length; t++)
            life += stintsOn[t] * types.get(t).lifeKm();
        return types.get(tyre).lifeKm() / life;
    }

    // The share of the race time these stints cost
    public double loss(List<Stint> stints, double wear){
        double lost = 0;
        for(Stint s : stints){
            TyreSupply.TyreType type = types.get(s.tyre());
            lost += (type.paceLoss() + averageWear(s.laps() * lapKm * wear / (type.lifeKm() * lifeScale))) * s.laps() / totalLaps + s.stopMillis() / 1000.0 / raceSeconds;
        }
        return lost;
    }

    // What the race score is multiplied by
    public double scoreFactor(List<Stint> stints, double wear){
        return Math.max(0.2, 1 - (loss(stints, wear) - plans.get(0).loss()) / gapFactor);
    }

    // The luck of a race in stints, as a roll: the average by laps, spread back out so that
    // splitting a race into stints doesn't even out the luck
    public static double paceRoll(List<Stint> stints, int dieSides){
        int laps = stints.stream().mapToInt(Stint::laps).sum();
        double average = 0, squares = 0;
        for(Stint s : stints){
            double share = (double) s.laps() / laps;
            average += share * s.roll();
            squares += share * share;
        }
        double middle = (dieSides + 1) / 2.0;
        return middle + (average - middle) / Math.sqrt(squares);
    }

    // A starter's race score. A car that retired keeps its race roll and pays no tyre costs, so
    // the retired are still listed by how far they got.
    public static double raceScore(RaceRules race, RaceStrategy strategy, List<Stint> stints, int raceRoll, boolean ranTheRace, double wear, double effective, double bonusPercent){
        boolean inStints = strategy != null && ranTheRace;
        double roll = inStints ? paceRoll(stints, race.dieSides()) : raceRoll;
        double factor = inStints ? strategy.scoreFactor(stints, wear) : 1;
        return Math.round(Math.max(1, race.rollBase() + roll) * effective * (1 + bonusPercent / 100.0) * factor * 100.0) / 100.0;
    }
}
