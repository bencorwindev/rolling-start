package io.rollingstart;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Money rules. All amounts are whole US dollars; multipliers and shares are
// fractions (0.05 = 5%). Results are rounded half up to whole dollars.
// 2.0: a series' size decides every amount in it: what its teams earn, pay and owe at most (the
// debt threshold is one size). It comes from where the series stands, not from how many tiers are
// below it (Ben): topSeriesSize x the pyramid's prestige ^ prestigePower, x secondTierShare for
// the second tier and again for the third, x lowerTierShare for each one below, and x specSize
// for a spec series. Never under SMALLEST.
// Income from the series is tierIncomeMultiplier x the size, plus incomePerExtraCar for each car
// past two (up to runningCostMaxCars), less lowerSeriesCut below the top tier.
// Running costs, paid by every team that raced: the size x (runningCostBase +
// runningCostPerCar x the series' cars per team), so 1.15x the size at two cars.
// 1.3.1: only the first runningCostMaxCars cars add to it (1.65x the size at four or
// more), so series with big teams (a Tour de France, karting) can make money (Ben).
public record EconomyRules(
        long topSeriesSize,
        double prestigePower,
        double secondTierShare,
        double lowerTierShare,
        double specSize,
        double incomePerExtraCar,
        double lowerSeriesCut,
        double tierIncomeMultiplier,
        double championPrizeMultiplier,
        double prizeStepPerPlace,
        double guaranteedSponsorship,
        double payDriverSponsorship,
        double maxResultsSponsorship,
        double maxRandomSponsorship,
        double minimumSalaryShare,
        double reserveSalaryMinShare,
        double runningCostBase,
        double runningCostPerCar,
        int runningCostMaxCars) {

    public static final long SMALLEST = 20_000;

    public EconomyRules {
        if(topSeriesSize < 1)
            throw new IllegalArgumentException("Top series size must be positive");
        nonNegative(prestigePower, "Prestige power");
        share(secondTierShare, "Second tier share");
        share(lowerTierShare, "Lower tier share");
        share(specSize, "Spec series size");
        nonNegative(incomePerExtraCar, "Income per extra car");
        nonNegative(lowerSeriesCut, "Lower series cut");
        nonNegative(tierIncomeMultiplier, "Tier income multiplier");
        nonNegative(championPrizeMultiplier, "Champion prize multiplier");
        nonNegative(prizeStepPerPlace, "Prize step");
        share(guaranteedSponsorship, "Guaranteed sponsorship");
        share(payDriverSponsorship, "Pay driver sponsorship");
        share(maxResultsSponsorship, "Results sponsorship");
        share(maxRandomSponsorship, "Random sponsorship");
        share(minimumSalaryShare, "Minimum salary share");
        share(reserveSalaryMinShare, "Reserve salary share");
        nonNegative(runningCostBase, "Running cost base");
        nonNegative(runningCostPerCar, "Running cost per car");
        if(runningCostMaxCars < 1)
            throw new IllegalArgumentException("Running cost car limit must be at least 1");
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
        return new EconomyRules(8_000_000, 1.5, 0.35, 0.5, 0.8, 0.15, 0.55, 1.7, 1.5, 0.125, 0.05, 0.05, 0.10, 0.10, 0.50, 0.5, 0.65, 0.25, 4);
    }

    public EconomyRules withTopSeriesSize(long size){
        return new EconomyRules(size, prestigePower, secondTierShare, lowerTierShare, specSize, incomePerExtraCar, lowerSeriesCut, tierIncomeMultiplier, championPrizeMultiplier, prizeStepPerPlace,
            guaranteedSponsorship, payDriverSponsorship, maxResultsSponsorship, maxRandomSponsorship, minimumSalaryShare, reserveSalaryMinShare, runningCostBase, runningCostPerCar, runningCostMaxCars);
    }

    // A series' size, and the debt threshold of each of its teams
    public long seriesSize(double prestige, int tier, boolean spec){
        if(tier < 1 || !(prestige > 0))
            throw new IllegalArgumentException("Tier and prestige must be positive");
        double size = topSeriesSize * Math.pow(prestige, prestigePower) * Math.pow(secondTierShare, Math.min(2, tier - 1)) * Math.pow(lowerTierShare, Math.max(0, tier - 3)) * (spec ? specSize : 1);
        return Math.max(SMALLEST, Math.round(size));
    }

    // A season's running costs for a team with `carsPerTeam` cars
    public long runningCosts(long threshold, int carsPerTeam){
        if(carsPerTeam < 1)
            throw new IllegalArgumentException("Cars per team must be at least 1");
        return round(BigDecimal.valueOf(threshold).multiply(BigDecimal.valueOf(runningCostBase)
            .add(BigDecimal.valueOf(runningCostPerCar).multiply(BigDecimal.valueOf(Math.min(carsPerTeam, runningCostMaxCars))))));
    }

    public long tierIncome(long size, int tier, int carsPerTeam){
        return times(size, Math.max(0, tierIncomeMultiplier + incomePerExtraCar * (Math.min(carsPerTeam, runningCostMaxCars) - 2) - (tier > 1 ? lowerSeriesCut : 0)));
    }

    // What a team finishing at `place` (which may fall between two) of `teams` can expect to have left
    // for its drivers: what comes in, with half the random sponsorship and no pay driver, less running costs
    public long payRoom(long size, int tier, int carsPerTeam, double place, int teams){
        double base = tierIncome(size, tier, carsPerTeam) + size * prizeShare(place, teams);
        double results = teams <= 1 ? 1 : (teams - place) / (teams - 1);
        return Math.max(0, Math.round(base * (1 + guaranteedSponsorship + maxResultsSponsorship * results + maxRandomSponsorship / 2)) - runningCosts(size, carsPerTeam));
    }

    // Prize money for a championship place in a series of `teams`: the champion gets the full multiplier and
    // each place below a step less, never below 0. 2.0: past PRIZE_GRID teams the steps shrink, so the last
    // of a big grid gets what the last of a normal one does (it used to be nothing from 13th down).
    public static final int PRIZE_GRID = 10;

    public long prizeMoney(long threshold, int place, int teams){
        if(place < 1)
            throw new IllegalArgumentException("Place must be at least 1");
        return round(BigDecimal.valueOf(threshold).multiply(BigDecimal.valueOf(prizeShare(place, teams))));
    }
    private double prizeShare(double place, int teams){
        double step = teams <= PRIZE_GRID ? prizeStepPerPlace : prizeStepPerPlace * (PRIZE_GRID - 1) / (teams - 1);
        return Math.max(0, championPrizeMultiplier - step * (place - 1));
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
