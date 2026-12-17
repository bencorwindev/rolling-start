package io.rollingstart;

// 2.1: selling single teams. A team is worth basePrice x its series' size, more or less by strength
// for each point of rating above or below its series' average (from least to most times as much).
// Nobody sells a team before it has raced minSeasons for them.
// Computer organizations sell each other a team with saleChance a season, or debtSaleChance in debt;
// one about to cut a team tries with troubleSaleChance. Debt and trouble bring the price down to
// debtPrice and troublePrice of the team's worth. A buyer keeps reserve x its debt threshold, the
// new team's included, and has fewer than mostInSeries teams in the series.
// Organization mode: askChance of the healthy ones name a price, askLeast to askMost times the
// team's worth; lastAskChance of those with only that team, whose organization closes. Somebody offers for a team of the player's with buyerChance, offerSpread either side
// of its worth; newcomerChance of them are new to the game.
public record TeamSaleRules(double basePrice, double strength, double least, double most, int minSeasons,
                            double saleChance, double debtSaleChance, double troubleSaleChance, double debtPrice, double troublePrice,
                            double reserve, int mostInSeries, double askChance, double lastAskChance, double askLeast, double askMost,
                            double buyerChance, double offerSpread, double newcomerChance) {
    public TeamSaleRules {
        for(double value : new double[]{basePrice, strength, least, reserve, askLeast, offerSpread})
            if(!(value >= 0))
                throw new IllegalArgumentException("Team sale amounts must not be negative");
        for(double chance : new double[]{saleChance, debtSaleChance, troubleSaleChance, debtPrice, troublePrice, askChance, lastAskChance, buyerChance, newcomerChance})
            if(!(chance >= 0 && chance <= 1))
                throw new IllegalArgumentException("Team sale chances and shares must be from 0 to 1");
        if(!(most >= least && askMost >= askLeast) || offerSpread > 1 || minSeasons < 1 || mostInSeries < 1)
            throw new IllegalArgumentException("Invalid team sale rules");
    }

    public static TeamSaleRules defaults(){
        return new TeamSaleRules(1.5, 1.5, 0.5, 2.0, 3, 0.03, 0.10, 0.6, 0.8, 0.6, 0.5, 2, 0.35, 0.15, 1.2, 1.6, 0.85, 0.1, 0.25);
    }

    // What a team is worth in a series of this size, for its rating less the series' average
    public long worth(long seriesSize, double above){
        return Math.round(seriesSize * basePrice * Math.max(least, Math.min(most, 1 + strength * above)));
    }
}
