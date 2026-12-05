package io.rollingstart;

import java.util.List;

// New teams, organizations and rookies.
//
// Teams: rating = teamRatingCenter plus two random amounts within teamRatingSpread
//   either way, so most land near the center. Expansion teams use the series'
//   current average minus expansionBelowAverage as their center and always stay
//   below that average.
// Organizations founded with a team: management style drawn with styleWeights (in
//   ManagementStyle order, a bell curve centered on Neutral); starting balance =
//   startingBalanceThresholds x the new team's debt threshold.
// Rookies: count = the larger of CareerRules.minRookies and open race seats minus
//   eligible free agents plus rookieBuffer. Age from rookieMinAge with
//   rookieAgeWeights; rating = rookieRatingCenter plus two random amounts within
//   rookieRatingSpread; prodigyChance of a prodigy starting prodigyRatingBonus
//   higher; femaleShare of rookies are women; localNationalityShare come from
//   countries already in the universe (weighted by how many teams and tracks have
//   them), the rest from any country.
// Starting field (a new career's first drivers): ages from startingMinAge with
//   startingAgeWeights; each starts as a rookie would and gains the progression
//   bands' expected changes for the years since rookieRatingAge.
// Rookie ratings (1.3) are centered for a rookie of rookieRatingAge; a younger rookie
//   starts lower by the progression bands' expected changes up to that age (a 14-year-old
//   about 0.3 lower than a 17-year-old), so debuting younger doesn't inflate ratings.
public record GenerationRules(
        double teamRatingCenter,
        double teamRatingSpread,
        double expansionBelowAverage,
        List<Integer> styleWeights,
        double startingBalanceThresholds,
        int rookieBuffer,
        int rookieMinAge,
        List<Integer> rookieAgeWeights,
        double rookieRatingCenter,
        double rookieRatingSpread,
        double prodigyChance,
        double prodigyRatingBonus,
        double femaleShare,
        double localNationalityShare,
        int startingMinAge,
        List<Integer> startingAgeWeights,
        int rookieRatingAge) {

    // Before 1.3: ratings centered at the youngest rookie age
    public GenerationRules(double teamRatingCenter, double teamRatingSpread, double expansionBelowAverage, List<Integer> styleWeights, double startingBalanceThresholds,
                           int rookieBuffer, int rookieMinAge, List<Integer> rookieAgeWeights, double rookieRatingCenter, double rookieRatingSpread, double prodigyChance,
                           double prodigyRatingBonus, double femaleShare, double localNationalityShare, int startingMinAge, List<Integer> startingAgeWeights){
        this(teamRatingCenter, teamRatingSpread, expansionBelowAverage, styleWeights, startingBalanceThresholds, rookieBuffer, rookieMinAge, rookieAgeWeights,
            rookieRatingCenter, rookieRatingSpread, prodigyChance, prodigyRatingBonus, femaleShare, localNationalityShare, startingMinAge, startingAgeWeights, rookieMinAge);
    }

    public GenerationRules {
        if(!(teamRatingCenter >= 0.5 && teamRatingCenter <= 2.5) || !(rookieRatingCenter >= 0.5 && rookieRatingCenter <= 2.5))
            throw new IllegalArgumentException("Rating centers must be between 0.5 and 2.5");
        if(!(teamRatingSpread >= 0 && expansionBelowAverage >= 0 && rookieRatingSpread >= 0 && prodigyRatingBonus >= 0 && startingBalanceThresholds >= 0))
            throw new IllegalArgumentException("Spreads, offsets and multipliers must not be negative");
        styleWeights = weights(styleWeights, ManagementStyle.values().length, "Style weights");
        if(rookieBuffer < 0 || rookieMinAge < 0 || rookieRatingAge < 0)
            throw new IllegalArgumentException("Rookie buffer and age must not be negative");
        rookieAgeWeights = weights(rookieAgeWeights, -1, "Rookie age weights");
        if(startingMinAge < 0)
            throw new IllegalArgumentException("Starting age must not be negative");
        startingAgeWeights = weights(startingAgeWeights, -1, "Starting age weights");
        if(!(prodigyChance >= 0 && prodigyChance <= 1) || !(femaleShare >= 0 && femaleShare <= 1) || !(localNationalityShare >= 0 && localNationalityShare <= 1))
            throw new IllegalArgumentException("Chances and shares must be between 0 and 1");
    }

    private static List<Integer> weights(List<Integer> weights, int size, String label){
        if(weights == null || weights.isEmpty() || (size >= 0 && weights.size() != size))
            throw new IllegalArgumentException(label + " need " + (size >= 0 ? size + " values" : "at least one value"));
        if(weights.stream().anyMatch(w -> w == null || w < 0) || weights.stream().mapToInt(Integer::intValue).sum() < 1)
            throw new IllegalArgumentException(label + " must not be negative and must not all be zero");
        return List.copyOf(weights);
    }

    public static GenerationRules defaults(){
        return new GenerationRules(
            1.5, 0.3, 0.2,
            List.of(1, 3, 8, 12, 8, 4, 2, 1), 2.0,
            5, 14, List.of(1, 1, 1), 0.9, 0.15, 0.05, 0.2,   // 1.3: rookies 14-16 (were 17-21)
            0.15, 0.5,
            17, List.of(2, 2, 2, 2, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 2, 2, 2, 2, 1, 1, 1, 1),   // ages 17-38
            17);
    }
}
