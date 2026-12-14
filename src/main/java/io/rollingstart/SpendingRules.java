package io.rollingstart;

import java.util.List;

// 2.0, Organization mode: spending between seasons, and race engineers' pay. Amounts are shares of
// the series' debt threshold.
//
// Before each season every part slips by `slip` of the way back to average. Money then buys
// mostGain x (1 - e^(-amount / scale)) on average, so each dollar buys less than the last:
// breakthrough of the time it's breakthroughGain x that, gain of the time gainFrom to gainTo x it,
// and otherwise up to littleGain x it. The average gain in the series comes off everybody's, so
// spending moves cars against each other without making them all faster.
// Facilities work the same way but nothing comes off: they fade by facilitiesFade and gain up to
// facilitiesGain, and a team's drivers improve by facilitiesBonus a season for each point its
// facilities are above the series' average (or that much less below it), never more than
// facilitiesMost either way.
// Staff and computer owners spend the share in styleShares (by style) of what the organization
// has above cushion x its threshold, never more than mostPerTeam x the threshold.
// A race engineer asks for basePay + skillPay x their skill a season at a team with two race
// seats, and less the more it has (half at four). Nobody offers more than
// payCap x the ask. One waiting for a better team refuses with waiting, anyone else with
// settled; OfferRules.underpaid and engineerOverpaid move that with the pay.
public record SpendingRules(
        double slip,
        double mostGain,
        double scale,
        double breakthrough,
        double breakthroughGain,
        double gain,
        double gainFrom,
        double gainTo,
        double littleGain,
        double facilitiesFade,
        double facilitiesGain,
        double facilitiesBonus,
        List<Double> styleShares,
        double cushion,
        double mostPerTeam,
        double basePay,
        double skillPay,
        double payCap,
        double waiting,
        double settled,
        double engineerOverpaid,
        double facilitiesMost) {

    private static final double FADE = 0.15, GAIN = 0.25, BONUS = 0.10, MOST = 0.05;

    public SpendingRules {
        if(facilitiesMost == 0){   // early 2.0 test careers: facilities were hardly worth buying
            facilitiesFade = FADE;
            facilitiesGain = GAIN;
            facilitiesBonus = BONUS;
            facilitiesMost = MOST;
        }
        for(double share : new double[]{slip, breakthrough, gain, breakthrough + gain, facilitiesFade, waiting, settled})
            if(!(share >= 0 && share <= 1 + 1e-9))
                throw new IllegalArgumentException("Spending chances and shares must be from 0 to 1");
        for(double value : new double[]{mostGain, breakthroughGain, gainFrom, gainTo, littleGain, facilitiesGain, facilitiesBonus, cushion, mostPerTeam, basePay, skillPay, engineerOverpaid, facilitiesMost})
            if(!(value >= 0))
                throw new IllegalArgumentException("Spending values must not be negative");
        if(!(scale > 0) || gainTo < gainFrom || !(payCap >= 1))
            throw new IllegalArgumentException("Invalid spending rules");
        if(styleShares == null || styleShares.size() != ManagementStyle.values().length || styleShares.stream().anyMatch(v -> v == null || !(v >= 0 && v <= 1)))
            throw new IllegalArgumentException("Spending shares by style need " + ManagementStyle.values().length + " values from 0 to 1");
        styleShares = List.copyOf(styleShares);
    }

    public static SpendingRules defaults(){
        return new SpendingRules(0.07, 0.20, 0.15, 0.10, 2.2, 0.65, 0.6, 1.3, 0.2,
            FADE, GAIN, BONUS,
            List.of(0.70, 0.50, 0.35, 0.25, 0.16, 0.10, 0.05, 0.0), 0.75, 1.0,
            0.02, 0.02, 2.5, 0.6, 0.05, 0.35, MOST);
    }

    public SpendingRules withoutDevelopment(){
        return new SpendingRules(0, 0, scale, breakthrough, breakthroughGain, gain, gainFrom, gainTo, littleGain, 0, 0, 0, styleShares.stream().map(s -> 0.0).toList(), cushion, mostPerTeam, basePay, skillPay, payCap, waiting, settled, engineerOverpaid, facilitiesMost);
    }

    // The share of the most money can buy that an amount buys, on average
    public double bought(long amount, long threshold){
        return 1 - Math.exp(-amount / (scale * threshold));
    }
    public double styleShare(ManagementStyle style){
        return styleShares.get(style.ordinal());
    }
}
