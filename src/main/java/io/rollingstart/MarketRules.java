package io.rollingstart;

// How the market values drivers and seats.
//
// A team values a driver at: rating + calendar-weighted track adjustments
//   (for the team's series), + carFitBonus when the driver's best track type is
//   the car's best, + potentialWeight x potential, + academyBonus for the team's
//   own academy drivers, + barredChampionBonus for a barred champion; all times a
//   random factor from teamValuationMin to teamValuationMax.
// A driver values a seat at: pyramid prestige x tierScoreStep^(tier - 1),
//   + teamStrengthWeight x team strength on that calendar (rating plus
//   calendar-weighted car adjustments, scaled from 0.5-2.5 to 0-1),
//   + academyLoyalty for their own academy's organization, + homeBonus for a team
//   of their nationality; times a random factor from driverValuationMin to
//   driverValuationMax; + salaryWeight x (offer / ask, at most 1).
// Reserve candidates are ranked by rating + reservePotentialWeight x potential +
//   academyBonus; reserves are paid the larger of the reserve minimum or
//   reserveAskShare of their ask.
// Organization loyalty (1.1): a driver racing or in reserve at another of the
//   organization's teams (this season or next) gets organizationBonus from the team
//   (and in the reserve ranking) and organizationLoyalty in their own seat value;
//   an academy member gets the academy bonus instead (the two don't stack).
// Endurance seats (1.2): in the secondary market each shared-car team signs, with
//   enduranceSeatChance, one driver from a series of single-driver cars whose main
//   calendar leaves at least half the team's races free (the one it values most).
public record MarketRules(
        double teamValuationMin,
        double teamValuationMax,
        double driverValuationMin,
        double driverValuationMax,
        double carFitBonus,
        double potentialWeight,
        double academyBonus,
        double barredChampionBonus,
        double tierScoreStep,
        double teamStrengthWeight,
        double academyLoyalty,
        double homeBonus,
        double salaryWeight,
        double reservePotentialWeight,
        double reserveAskShare,
        double organizationBonus,
        double organizationLoyalty,
        double enduranceSeatChance) {

    public MarketRules(double teamValuationMin, double teamValuationMax, double driverValuationMin, double driverValuationMax, double carFitBonus,
                       double potentialWeight, double academyBonus, double barredChampionBonus, double tierScoreStep, double teamStrengthWeight,
                       double academyLoyalty, double homeBonus, double salaryWeight, double reservePotentialWeight, double reserveAskShare,
                       double organizationBonus, double organizationLoyalty){
        this(teamValuationMin, teamValuationMax, driverValuationMin, driverValuationMax, carFitBonus, potentialWeight, academyBonus, barredChampionBonus,
            tierScoreStep, teamStrengthWeight, academyLoyalty, homeBonus, salaryWeight, reservePotentialWeight, reserveAskShare, organizationBonus, organizationLoyalty, 0.5);
    }

    // Without organization loyalty
    public MarketRules(double teamValuationMin, double teamValuationMax, double driverValuationMin, double driverValuationMax, double carFitBonus,
                       double potentialWeight, double academyBonus, double barredChampionBonus, double tierScoreStep, double teamStrengthWeight,
                       double academyLoyalty, double homeBonus, double salaryWeight, double reservePotentialWeight, double reserveAskShare){
        this(teamValuationMin, teamValuationMax, driverValuationMin, driverValuationMax, carFitBonus, potentialWeight, academyBonus, barredChampionBonus,
            tierScoreStep, teamStrengthWeight, academyLoyalty, homeBonus, salaryWeight, reservePotentialWeight, reserveAskShare, 0, 0, 0.5);
    }

    public MarketRules {
        if(teamValuationMin <= 0 || teamValuationMax < teamValuationMin)
            throw new IllegalArgumentException("Team valuation range must be positive with maximum at least minimum");
        if(driverValuationMin <= 0 || driverValuationMax < driverValuationMin)
            throw new IllegalArgumentException("Driver valuation range must be positive with maximum at least minimum");
        for(double weight : new double[]{carFitBonus, potentialWeight, academyBonus, barredChampionBonus, teamStrengthWeight, academyLoyalty, homeBonus, salaryWeight,
                reservePotentialWeight, organizationBonus, organizationLoyalty})
            if(!(weight >= 0))
                throw new IllegalArgumentException("Weights must not be negative");
        if(!(tierScoreStep > 0 && tierScoreStep <= 1))
            throw new IllegalArgumentException("Tier score step must be above 0 and at most 1");
        if(!(enduranceSeatChance >= 0 && enduranceSeatChance <= 1))
            throw new IllegalArgumentException("Endurance seat chance must be between 0 and 1");
        if(!(reserveAskShare >= 0 && reserveAskShare <= 1))
            throw new IllegalArgumentException("Reserve ask share must be between 0 and 1");
    }

    public static MarketRules defaults(){
        return new MarketRules(0.85, 1.15, 0.92, 1.08, 0.1, 0.5, 0.25, 0.1, 0.6, 0.5, 0.4, 0.1, 0.2, 0.5, 0.5, 0.08, 0.15, 0.5);   // 1.1: academy 0.25/0.4 (was 0.15/0.3), organization 0.08/0.15
    }

    public double tierScore(int tier){
        return Math.pow(tierScoreStep, tier - 1);
    }
}
