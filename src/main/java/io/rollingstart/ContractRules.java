package io.rollingstart;

import java.util.List;

// Offseason contract endings (step 6) and re-signing (step 7).
//
// Step 6: an academy driver with CareerRules.academyDropChanceAfter underperforming
//   seasons in a row is dropped with academyDropChance (certain from
//   academyDropCertainAfter); a team uses a triggered release clause with
//   releaseClauseUseChance.
// Step 7: a team wants to keep an expiring driver with reSignBase (reserveReSignBase
//   for reserves), plus reSignPerPlace for each championship place above expected
//   (minus below, capped at reSignResultsCap), plus or minus reSignRatingAdjust for
//   being rated at or above / below the series' average driver, minus
//   reSignAgePenalty per year over reSignAgePenaltyFrom; clamped to reSignMin-reSignMax.
//   The driver refuses with refuseBase, plus refuseOutgrown after finishing in the
//   top outgrownTopPlaces of a series below tier 1, plus refuseOtherAcademy when in
//   another organization's academy and the team isn't tier 1.
//   1.3.1: a driver rated above the series' average driver also refuses with up to
//   refuseWeakTeam more, in proportion to how far the team's car is behind the
//   series' best (the whole amount at weakTeamGap or more behind): stars leave
//   slow cars for fast ones.
//   Race contract length comes from lengthBands (by age next season), plus
//   potentialBonusSeasons for prodigies with potential left or anyone whose
//   potential is at least highPotential (capped at CareerRules' maximum).
//   A new race contract has a release clause with releaseClauseChance, or
//   releaseClauseBelowBestChance when the driver is rated releaseClauseGap or more
//   below the team's best driver.
public record ContractRules(
        double academyDropChance,
        double releaseClauseUseChance,
        double reSignBase,
        double reserveReSignBase,
        double reSignPerPlace,
        double reSignResultsCap,
        double reSignRatingAdjust,
        int reSignAgePenaltyFrom,
        double reSignAgePenalty,
        double reSignMin,
        double reSignMax,
        double refuseBase,
        double refuseOutgrown,
        int outgrownTopPlaces,
        double refuseOtherAcademy,
        List<LengthBand> lengthBands,
        double highPotential,
        int potentialBonusSeasons,
        double releaseClauseChance,
        double releaseClauseBelowBestChance,
        double releaseClauseGap,
        double refuseWeakTeam,
        double weakTeamGap) {

    public ContractRules(double academyDropChance, double releaseClauseUseChance, double reSignBase, double reserveReSignBase, double reSignPerPlace,
                         double reSignResultsCap, double reSignRatingAdjust, int reSignAgePenaltyFrom, double reSignAgePenalty, double reSignMin,
                         double reSignMax, double refuseBase, double refuseOutgrown, int outgrownTopPlaces, double refuseOtherAcademy,
                         List<LengthBand> lengthBands, double highPotential, int potentialBonusSeasons, double releaseClauseChance,
                         double releaseClauseBelowBestChance, double releaseClauseGap){
        this(academyDropChance, releaseClauseUseChance, reSignBase, reserveReSignBase, reSignPerPlace, reSignResultsCap, reSignRatingAdjust,
            reSignAgePenaltyFrom, reSignAgePenalty, reSignMin, reSignMax, refuseBase, refuseOutgrown, outgrownTopPlaces, refuseOtherAcademy,
            lengthBands, highPotential, potentialBonusSeasons, releaseClauseChance, releaseClauseBelowBestChance, releaseClauseGap, 0, 0.5);
    }

    public ContractRules {
        for(double chance : new double[]{academyDropChance, releaseClauseUseChance, reSignBase, reserveReSignBase, reSignMin, reSignMax,
                refuseBase, refuseOutgrown, refuseOtherAcademy, releaseClauseChance, releaseClauseBelowBestChance, refuseWeakTeam})
            if(!(chance >= 0 && chance <= 1))
                throw new IllegalArgumentException("Chances must be between 0 and 1");
        if(reSignMax < reSignMin)
            throw new IllegalArgumentException("Re-sign maximum must be at least the minimum");
        if(!(reSignPerPlace >= 0 && reSignResultsCap >= 0 && reSignRatingAdjust >= 0 && reSignAgePenalty >= 0 && highPotential >= 0 && releaseClauseGap >= 0))
            throw new IllegalArgumentException("Adjustments must not be negative");
        if(reSignAgePenaltyFrom < 0 || outgrownTopPlaces < 0 || potentialBonusSeasons < 0)
            throw new IllegalArgumentException("Ages, places and seasons must not be negative");
        if(!(weakTeamGap > 0))
            throw new IllegalArgumentException("Weak team gap must be positive");
        if(lengthBands == null || lengthBands.isEmpty() || lengthBands.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("Length bands must not be empty");
        for(int i = 1; i < lengthBands.size(); i++)
            if(lengthBands.get(i).fromAge() <= lengthBands.get(i - 1).fromAge())
                throw new IllegalArgumentException("Length bands must be in rising age order");
        lengthBands = List.copyOf(lengthBands);
    }

    public static ContractRules defaults(){
        return new ContractRules(
            0.5, 0.5,
            0.78, 0.75, 0.10, 0.30, 0.10, 32, 0.10, 0.05, 0.95,   // 1.3: reSignBase 0.78 (was 0.60)
            0.10, 0.40, 3, 0.40,
            List.of(new LengthBand(0, 1, 2), new LengthBand(23, 2, 3), new LengthBand(30, 1, 2), new LengthBand(34, 1, 1)),
            0.3, 1,
            0.20, 0.50, 0.2,
            0.5, 0.5);   // 1.3.1
    }

    public LengthBand lengthBand(int age){
        LengthBand band = lengthBands.get(0);
        for(LengthBand candidate : lengthBands)
            if(age >= candidate.fromAge())
                band = candidate;
        return band;
    }
}
