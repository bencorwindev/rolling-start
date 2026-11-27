package io.rollingstart;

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
        int centerWeight) {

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
    }

    public static FinanceRules defaults(){
        return new FinanceRules(2.0, 1.0, 0.5, 0.25, 4, 5.0, 0.10, 0.10, 0.15, 0.25, 0.10, 0.10, 2);
    }

    public double askMultiplier(double rating, double potential, int championships){
        double multiplier = 1 + askRatingFactor * Math.max(0, rating - askRatingFloor) + askPotentialFactor * potential
            + askPerChampionship * Math.min(championships, askMaxChampionships);
        return Math.min(askCap, multiplier);
    }
}
