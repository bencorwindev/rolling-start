package io.rollingstart;

// 2.0: what car parts are worth.
//
// Rating = aeroShare × aerodynamics + chassisShare × chassis + powertrainShare × the
//   powertrain's performance (the shares add up to 1, so an average car is average).
// Track strengths come from aerodynamics − chassis: ovalLean of it is gained on ovals and
//   streetLean lost on street circuits; road circuits make up the difference.
// Breakdowns: a car's DNF odds are multiplied by breakdownEffect to the power of how far its
//   reliability is below average, powertrainReliabilityShare of which is the powertrain's.
// Powertrains: a series has a maker for every teamsPerMaker teams, up to maxMakers, besides
//   the independent supplier. A new one joins with newMakerChance a season while there are
//   fewer, and each stops with quitChance (never a series' last maker), plus quitInDebt while its
//   organization is in debt and quitIdle after idleSeasons in a row without a customer. Only
//   organizations out of debt start building, likelier the stronger their team and the bigger
//   a spender they are. A new powertrain clusters around average within
//   newPowertrainSpread (twice). Customers look around with switchChance a season.
// Powertrain money, as shares of the series' debt threshold a season: a team buying one pays
//   powertrainPrice, which used to be part of every team's running costs, so running costs
//   fall by as much for everyone racing a powertrain. A maker pays powertrainCost to build
//   its own and gets makerPayment from the series. At the defaults a maker with one team and
//   no customers breaks even against buying, and every customer is profit.
public record CarRules(
        double aeroShare,
        double chassisShare,
        double powertrainShare,
        double ovalLean,
        double streetLean,
        double breakdownEffect,
        double powertrainReliabilityShare,
        int teamsPerMaker,
        int maxMakers,
        double newMakerChance,
        double quitChance,
        double newPowertrainSpread,
        double switchChance,
        double powertrainPrice,
        double makerPayment,
        double powertrainCost,
        double quitInDebt,
        double quitIdle,
        int idleSeasons) {

    public CarRules {
        if(!(aeroShare > 0 && chassisShare > 0 && powertrainShare >= 0) || Math.abs(aeroShare + chassisShare + powertrainShare - 1) > 1e-9)
            throw new IllegalArgumentException("The car's shares must be positive and add up to 1");
        if(!(ovalLean >= 0 && streetLean >= 0 && ovalLean + streetLean > 0))
            throw new IllegalArgumentException("Track leans must not be negative");
        if(!(breakdownEffect >= 1) || !(newPowertrainSpread >= 0 && newPowertrainSpread <= 0.5))
            throw new IllegalArgumentException("Breakdown effect must be at least 1 and the powertrain spread from 0 to 0.5");
        if(!(chance(powertrainReliabilityShare) && chance(newMakerChance) && chance(quitChance) && chance(quitInDebt) && chance(quitIdle) && chance(switchChance)))
            throw new IllegalArgumentException("Shares and chances must be between 0 and 1");
        if(!(powertrainPrice >= 0 && makerPayment >= 0 && powertrainCost >= 0))
            throw new IllegalArgumentException("Powertrain money must not be negative");
        if(teamsPerMaker < 1 || maxMakers < 0 || idleSeasons < 1)
            throw new IllegalArgumentException("Teams per maker and idle seasons must be positive and makers not negative");
    }

    private static boolean chance(double value){
        return value >= 0 && value <= 1;
    }

    public static CarRules defaults(){
        return new CarRules(0.35, 0.35, 0.30, 0.25, 0.20, 2.5, 0.5, 3, 5, 0.25, 0.03, 0.3, 0.15, 0.15, 0.15, 0.30, 0.35, 0.35, 3);
    }

    public double rating(CarParts parts, double powertrain){
        return Math.max(0.5, Math.min(2.5, aeroShare * parts.aerodynamics() + chassisShare * parts.chassis() + powertrainShare * powertrain));
    }

    public TrackAdjustments trackStrengths(CarParts parts){
        double difference = parts.aerodynamics() - parts.chassis();
        double limit = TrackAdjustments.LIMIT / Math.max(ovalLean, streetLean);
        difference = Math.max(-limit, Math.min(limit, difference));
        return TrackAdjustments.ofCar(ovalLean * difference, -streetLean * difference);
    }

    // The multiplier on the car's DNF odds (1 for an average car), to the thousandth
    public double breakdownFactor(double carReliability, double powertrainReliability, double center){
        double reliability = (1 - powertrainReliabilityShare) * carReliability + powertrainReliabilityShare * powertrainReliability;
        return Math.round(Math.pow(breakdownEffect, center - reliability) * 1000.0) / 1000.0;
    }

    // Parts giving this rating exactly and the nearest track strengths these parts can give
    // (for teams from before 2.0, and new teams whose rating is rolled)
    public CarParts partsFor(double rating, TrackAdjustments strengths, double reliability, double powertrain){
        double own = aeroShare + chassisShare;
        double average = CarParts.clamp((rating - powertrainShare * powertrain) / own);
        double road = streetLean - ovalLean;
        double difference = (ovalLean * strengths.getAdjustment(TrackType.OVAL) - streetLean * strengths.getAdjustment(TrackType.STREET) + road * strengths.getAdjustment(TrackType.ROAD))
            / (ovalLean * ovalLean + streetLean * streetLean + road * road);
        double aero = difference * chassisShare / own, chassis = -difference * aeroShare / own;
        // The strengths give way where a part would pass its limits, so the rating stays exact
        double fit = Math.min(1, Math.min(room(average, aero), room(average, chassis)));
        return new CarParts(CarParts.clamp(average + fit * aero), CarParts.clamp(average + fit * chassis), CarParts.clamp(reliability));
    }

    private static double room(double average, double change){
        return change == 0 ? 1 : (change > 0 ? CarParts.MAX - average : average - CarParts.MIN) / Math.abs(change);
    }

    // The same car with another powertrain: its own parts make up the difference
    public CarParts keepingRating(CarParts parts, double oldPowertrain, double newPowertrain){
        double shift = powertrainShare * (oldPowertrain - newPowertrain) / (aeroShare + chassisShare);
        return new CarParts(CarParts.clamp(parts.aerodynamics() + shift), CarParts.clamp(parts.chassis() + shift), parts.reliability());
    }

    // How far each part drifts for cars in a series to spread as much as team ratings drifting
    // by up to teamRange did. Only the team's own parts count: a powertrain is shared by
    // several teams (by all of them in a spec series), so it sets them apart much less.
    public double partRange(double teamRange){
        return teamRange / Math.sqrt(aeroShare * aeroShare + chassisShare * chassisShare);
    }
}
