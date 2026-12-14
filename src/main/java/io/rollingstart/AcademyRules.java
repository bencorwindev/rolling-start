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
// 2.0: prestige isn't everything (Ben). A driver also likes an academy with a team from their own
// country (+ homeBonus), with a record of getting drivers into top series (+ recordBonus x the share
// of those who joined in the last RECORD_SEASONS seasons who made it) and with room for them
// (+ seatBonus x the organization's race seats / (those seats + its academy's drivers)). Above all
// they like to be wanted: + pickBonus for an academy's first choice, and a fifth of it less for
// each choice after that.
public record AcademyRules(
        List<Integer> offersByStyle,
        double sizeMultiple,
        double oversizeFactor,
        double potentialWeight,
        double ownDriverBonus,
        double loyaltyBonus,
        double homeBonus,
        double recordBonus,
        double seatBonus,
        double pickBonus) {

    public static final int RECORD_SEASONS = 10, PICKS = 5;

    public AcademyRules {
        if(offersByStyle == null || offersByStyle.size() != ManagementStyle.values().length || offersByStyle.stream().anyMatch(o -> o == null || o < 0))
            throw new IllegalArgumentException("Academy offers need " + ManagementStyle.values().length + " values, none negative");
        offersByStyle = List.copyOf(offersByStyle);
        if(!(sizeMultiple >= 0))
            throw new IllegalArgumentException("Academy size multiple must not be negative");
        if(!(oversizeFactor > 0 && oversizeFactor <= 1))
            throw new IllegalArgumentException("Oversize factor must be above 0 and at most 1");
        if(!(potentialWeight >= 0 && ownDriverBonus >= 0 && loyaltyBonus >= 0 && homeBonus >= 0 && recordBonus >= 0 && seatBonus >= 0 && pickBonus >= 0))
            throw new IllegalArgumentException("Weights must not be negative");
    }

    // Drivers look at prestige and loyalty only, as before 2.0
    public AcademyRules(List<Integer> offersByStyle, double sizeMultiple, double oversizeFactor, double potentialWeight, double ownDriverBonus, double loyaltyBonus){
        this(offersByStyle, sizeMultiple, oversizeFactor, potentialWeight, ownDriverBonus, loyaltyBonus, 0, 0, 0, 0);
    }

    public static AcademyRules defaults(){
        return new AcademyRules(List.of(4, 4, 3, 3, 2, 2, 1, 0), 1.5, 0.75, 0.5, 0.15, 0.3, 0.15, 0.2, 0.3, 0.5);   // 1.1: was 3, 3, 2, 2, 1, 1, 0, 0
    }

    // choice: 0 for an academy's first
    public double pickBonus(int choice){
        return pickBonus * Math.max(0, PICKS - choice) / PICKS;
    }

    public int offers(ManagementStyle style){
        return offersByStyle.get(style.ordinal());
    }
}
