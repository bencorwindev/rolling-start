package io.rollingstart;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Money rules. All amounts are whole US dollars; multipliers and shares are
// fractions (0.05 = 5%). Results are rounded half up to whole dollars.
// A team's debt threshold depends on its tier: lowestTierDebtThreshold at its
// pyramid's lowest tier, doubling for each tier up.
public record EconomyRules(
        long lowestTierDebtThreshold,
        double tierIncomeMultiplier,
        double championPrizeMultiplier,
        double prizeStepPerPlace,
        double guaranteedSponsorship,
        double payDriverSponsorship,
        double maxResultsSponsorship,
        double maxRandomSponsorship,
        double minimumSalaryShare,
        double reserveSalaryMinShare) {

    public EconomyRules {
        if(lowestTierDebtThreshold < 1)
            throw new IllegalArgumentException("Lowest tier debt threshold must be positive");
        nonNegative(tierIncomeMultiplier, "Tier income multiplier");
        nonNegative(championPrizeMultiplier, "Champion prize multiplier");
        nonNegative(prizeStepPerPlace, "Prize step");
        share(guaranteedSponsorship, "Guaranteed sponsorship");
        share(payDriverSponsorship, "Pay driver sponsorship");
        share(maxResultsSponsorship, "Results sponsorship");
        share(maxRandomSponsorship, "Random sponsorship");
        share(minimumSalaryShare, "Minimum salary share");
        share(reserveSalaryMinShare, "Reserve salary share");
    }

    private static void nonNegative(double value, String label){
        if(!(value >= 0))
            throw new IllegalArgumentException(label + " must not be negative");
    }
    private static void share(double value, String label){
        if(!(value >= 0 && value <= 1))
            throw new IllegalArgumentException(label + " must be between 0 and 1");
    }

    public static EconomyRules defaults(){
        return new EconomyRules(500_000, 2.0, 1.5, 0.125, 0.05, 0.05, 0.10, 0.10, 0.80, 0.5);
    }

    // Debt threshold for a team at `tier` in a pyramid whose lowest tier is `lowestTier`
    public long debtThreshold(int tier, int lowestTier){
        if(tier < 1 || lowestTier < tier)
            throw new IllegalArgumentException("Tier must be between 1 and the pyramid's lowest tier");
        long threshold = lowestTierDebtThreshold;
        for(int step = tier; step < lowestTier; step++)
            threshold = Math.multiplyExact(threshold, 2L);
        return threshold;
    }

    public long tierIncome(long threshold){
        return times(threshold, tierIncomeMultiplier);
    }

    // Prize money for a championship place: champion gets the full multiplier, each place below gets one step less, never below 0
    public long prizeMoney(long threshold, int place){
        if(place < 1)
            throw new IllegalArgumentException("Place must be at least 1");
        BigDecimal multiplier = BigDecimal.valueOf(championPrizeMultiplier)
            .subtract(BigDecimal.valueOf(prizeStepPerPlace).multiply(BigDecimal.valueOf(place - 1L)));
        if(multiplier.signum() <= 0)
            return 0;
        return round(BigDecimal.valueOf(threshold).multiply(multiplier));
    }

    // Minimum salary per race seat: a share of the threshold split across the series' cars per team
    public long minimumSalary(long threshold, int carsPerTeam){
        if(carsPerTeam < 1)
            throw new IllegalArgumentException("Cars per team must be at least 1");
        return round(BigDecimal.valueOf(threshold).multiply(BigDecimal.valueOf(minimumSalaryShare))
            .divide(BigDecimal.valueOf(carsPerTeam), 10, RoundingMode.HALF_UP));
    }

    public long minimumReserveSalary(long minimumSalary){
        return times(minimumSalary, reserveSalaryMinShare);
    }

    private static long times(long amount, double multiplier){
        if(amount < 0)
            throw new IllegalArgumentException("Amount must not be negative");
        return round(BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(multiplier)));
    }

    private static long round(BigDecimal value){
        return value.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }
}
