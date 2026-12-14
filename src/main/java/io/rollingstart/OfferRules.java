package io.rollingstart;

// 2.0: offers an organization makes its own drivers for next season, before anyone reaches the
// market: during the season once openShare of the driver's races have run, and in offseason
// step 7. A driver who refuses can be asked `tries` times a season, retryRaces races apart, and
// once more in the offseason. They can stay or move to another of the organization's teams.
//
// Refusal starts from ContractRules' re-signing chances (outgrown, weak car, other academy), then:
//   + underpaid x the share of the ask that's missing, or - overpaid x the share above it (up to mostOverpaid)
//   - stepUp for a move up, - promotion for a reserve or academy driver given a race seat
//   + lowerPrestige for a step down in prestige, less veteranEase for each year over primeUntil
// always between leastRefusal and mostRefusal.
//
// Staff: staffChance a season that a team tries to keep its best driver early, when the contract
// is ending. In step 7, moveChance that a free seat goes to the organization's own best driver
// below it, if worth at least the series' average less readyMargin; a driver of veteranAge or
// more losing their seat that way, or rated below that average, may go to a lower-prestige team.
public record OfferRules(
        double openShare,
        int tries,
        int retryRaces,
        double underpaid,
        double overpaid,
        double mostOverpaid,
        double stepUp,
        double promotion,
        double lowerPrestige,
        int primeUntil,
        double veteranEase,
        double leastRefusal,
        double mostRefusal,
        double staffChance,
        double moveChance,
        double readyMargin,
        int veteranAge) {

    public OfferRules {
        for(double chance : new double[]{openShare, leastRefusal, mostRefusal, staffChance, moveChance})
            if(!(chance >= 0 && chance <= 1))
                throw new IllegalArgumentException("Offer chances must be between 0 and 1");
        for(double weight : new double[]{underpaid, overpaid, mostOverpaid, stepUp, promotion, lowerPrestige, veteranEase, readyMargin})
            if(!(weight >= 0))
                throw new IllegalArgumentException("Offer weights must not be negative");
        if(tries < 1 || retryRaces < 0 || leastRefusal > mostRefusal)
            throw new IllegalArgumentException("Invalid offer rules");
    }

    public static OfferRules defaults(){
        return new OfferRules(0.25, 2, 3, 1.0, 0.3, 0.15, 0.15, 0.1, 0.5, 30, 0.07, 0.02, 0.95, 0.3, 0.6, 0.05, 33);
    }

    // Staff never act early; only the player's offers are left
    public OfferRules withoutStaff(){
        return new OfferRules(openShare, tries, retryRaces, underpaid, overpaid, mostOverpaid, stepUp, promotion, lowerPrestige, primeUntil, veteranEase, leastRefusal, mostRefusal, 0, 0, readyMargin, veteranAge);
    }
}
