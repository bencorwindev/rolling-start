package io.rollingstart;

import java.util.List;

// Salary asks, spending, pay drivers and management changes. (Money amounts
// themselves are in EconomyRules.)
//
// Salary ask = the offering tier's minimum salary x askMultiplier: 1, plus
//   askRatingFactor per point of rating above askRatingFloor, plus askPotentialFactor
//   x potential, plus askPerChampionship per championship (up to
//   askMaxChampionships), capped at askCap. Salaries are flat across a contract.
// A priority target is a team's top choice valued at least priorityMargin above
//   its second; styles that may exceed their spending cap can pay it the full ask.
// A pay driver is rolled with payDriverChance at signing, at most one per team.
// Management changes each offseason with styleChangeBase, plus styleChangeAfterCut
//   after a cut, plus styleChangePerDebtSeason for each season in a row ending in
//   debt, minus styleChangeAfterProfit after a profitable season. After a cut, moves
//   toward Neutral are centerWeight times as likely.
// 2.0, spending by style (in ManagementStyle order, biggest spender first; Ben: the big spenders more
//   extreme than the savers). For a season's salaries an organization allows payShares of
//   what its teams can pay and break even (World.payRoom), plus savingsShares of what its balance has
//   above savingsCushion x its debt threshold. Salaries may reach its balance plus debtAllowed x the
//   threshold. It offers at most bids x what a driver asks for, so Reckless owners outbid others
//   and run into debt while Extra Stingy ones hardly ever do.
public record FinanceRules(
        double askRatingFactor,
        double askRatingFloor,
        double askPotentialFactor,
        double askPerChampionship,
        int askMaxChampionships,
        double askCap,
        double priorityMargin,
        double payDriverChance,
        double styleChangeBase,
        double styleChangeAfterCut,
        double styleChangePerDebtSeason,
        double styleChangeAfterProfit,
        int centerWeight,
        List<Double> payShares,
        List<Double> bids,
        List<Double> savingsShares,
        List<Double> debtAllowed,
        double savingsCushion) {

    public FinanceRules {
        if(!(askRatingFactor >= 0 && askPotentialFactor >= 0 && askPerChampionship >= 0 && priorityMargin >= 0))
            throw new IllegalArgumentException("Ask factors and the priority margin must not be negative");
        if(askMaxChampionships < 0 || centerWeight < 1)
            throw new IllegalArgumentException("Championship cap must not be negative and center weight must be at least 1");
        if(!(askCap >= 1))
            throw new IllegalArgumentException("Ask cap must be at least 1");
        for(double chance : new double[]{payDriverChance, styleChangeBase, styleChangeAfterCut, styleChangePerDebtSeason, styleChangeAfterProfit})
            if(!(chance >= 0 && chance <= 1))
                throw new IllegalArgumentException("Chances must be between 0 and 1");
        payShares = byStyle(payShares);
        bids = byStyle(bids);
        savingsShares = byStyle(savingsShares);
        debtAllowed = byStyle(debtAllowed);
        if(!(savingsCushion >= 0))
            throw new IllegalArgumentException("Savings cushion must not be negative");
    }

    private static List<Double> byStyle(List<Double> values){
        if(values == null || values.size() != ManagementStyle.values().length || values.stream().anyMatch(v -> v == null || !(v >= 0)))
            throw new IllegalArgumentException("Spending by style needs " + ManagementStyle.values().length + " values, none negative");
        return List.copyOf(values);
    }

    public static FinanceRules defaults(){
        return new FinanceRules(3.2, 1.0, 0.8, 0.4, 4, 8.0, 0.10, 0.10, 0.15, 0.25, 0.10, 0.10, 2,
            List.of(2.4, 1.3, 0.98, 0.9, 0.82, 0.75, 0.65, 0.5), List.of(2.6, 1.5, 1.1, 1.0, 1.0, 0.95, 0.9, 0.8),
            List.of(0.5, 0.25, 0.12, 0.08, 0.06, 0.04, 0.02, 0.0), List.of(2.25, 1.4, 0.75, 0.5, 0.25, 0.0, 0.0, 0.0), 1.5);
    }

    public double askMultiplier(double rating, double potential, int championships){
        double multiplier = 1 + askRatingFactor * Math.max(0, rating - askRatingFloor) + askPotentialFactor * potential
            + askPerChampionship * Math.min(championships, askMaxChampionships);
        return Math.min(askCap, multiplier);
    }

    public double payShare(ManagementStyle style){ return payShares.get(style.ordinal()); }
    public double bid(ManagementStyle style){ return bids.get(style.ordinal()); }
    public double savingsShare(ManagementStyle style){ return savingsShares.get(style.ordinal()); }
    public double debtAllowed(ManagementStyle style){ return debtAllowed.get(style.ordinal()); }
}
