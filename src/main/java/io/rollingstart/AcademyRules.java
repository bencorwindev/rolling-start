package io.rollingstart;

import java.util.List;

// Academy recruitment (offseason step 9).
//
// Each organization recruits up to offersByStyle places a season (one value per
// management style, Reckless first). It ranks eligible drivers by rating +
// potentialWeight x potential, times the market's team valuation range,
// + ownDriverBonus for a driver racing for one of its teams next season.
// A driver rates an academy by its best team's pyramid prestige x tier score,
// x oversizeFactor for each member above sizeMultiple x the organization's race
// seats, times the market's driver valuation range, + loyaltyBonus when the
// driver races for that organization next season.
public record AcademyRules(
        List<Integer> offersByStyle,
        double sizeMultiple,
        double oversizeFactor,
        double potentialWeight,
        double ownDriverBonus,
        double loyaltyBonus) {

    public AcademyRules {
        if(offersByStyle == null || offersByStyle.size() != ManagementStyle.values().length || offersByStyle.stream().anyMatch(o -> o == null || o < 0))
            throw new IllegalArgumentException("Academy offers need " + ManagementStyle.values().length + " values, none negative");
        offersByStyle = List.copyOf(offersByStyle);
        if(!(sizeMultiple >= 0))
            throw new IllegalArgumentException("Academy size multiple must not be negative");
        if(!(oversizeFactor > 0 && oversizeFactor <= 1))
            throw new IllegalArgumentException("Oversize factor must be above 0 and at most 1");
        if(!(potentialWeight >= 0 && ownDriverBonus >= 0 && loyaltyBonus >= 0))
            throw new IllegalArgumentException("Weights must not be negative");
    }

    public static AcademyRules defaults(){
        return new AcademyRules(List.of(4, 4, 3, 3, 2, 2, 1, 0), 1.5, 0.75, 0.5, 0.15, 0.3);   // 1.1: was 3, 3, 2, 2, 1, 1, 0, 0
    }

    public int offers(ManagementStyle style){
        return offersByStyle.get(style.ordinal());
    }
}
