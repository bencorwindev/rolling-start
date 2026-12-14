package io.rollingstart;

// 2.0: owners' legacy scores, and selling and handing over an organization in Organization mode.
// A season brings teamTitle and driverTitle for each title, wins x the share of the series' races
// a team won, and place for each place a team finished higher than the season before, up to
// mostPlaces. Each tier below the top counts tierShare of the one above. An academy driver's
// first season in a top series brings graduate. The score is the average over the seasons
// someone owned an organization; after rankedAfter of them they're ranked.
// When the player looks for a buyer, one comes with buyerChance, or debtBuyerChance in debt. Every
// offseason one comes unasked with approachChance, or titleApproachChance after a title, and pays
// up to approachPremium more than the usual price.
// An heir is OwnerRules.ADULT to oldestHeir years old and at least generation younger than their parent.
public record LegacyRules(double teamTitle, double driverTitle, double wins, double place, int mostPlaces, double graduate, double tierShare, int rankedAfter,
                          double buyerChance, double debtBuyerChance, double approachChance, double titleApproachChance, double approachPremium, int oldestHeir, int generation) {
    public LegacyRules {
        for(double value : new double[]{teamTitle, driverTitle, wins, place, mostPlaces, graduate, approachPremium})
            if(!(value >= 0))
                throw new IllegalArgumentException("Legacy points must not be negative");
        for(double chance : new double[]{tierShare, buyerChance, debtBuyerChance, approachChance, titleApproachChance})
            if(!(chance >= 0 && chance <= 1))
                throw new IllegalArgumentException("Legacy chances and shares must be from 0 to 1");
        if(rankedAfter < 1 || oldestHeir < OwnerRules.ADULT || generation < 1)
            throw new IllegalArgumentException("Invalid legacy rules");
    }

    public static LegacyRules defaults(){
        return new LegacyRules(10, 8, 5, 1, 3, 1, 0.5, 10, 0.9, 0.4, 0.06, 0.20, 0.2, 40, 18);
    }

    public double tierWeight(int tier){
        return Math.pow(tierShare, tier - 1);
    }
}
