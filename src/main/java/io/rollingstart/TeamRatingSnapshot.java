package io.rollingstart;

// A team's car as it stood at the start of a season: its rating and track strengths, the
// multiplier on its DNF odds, the powertrain it ran, how fast it wears tyres (1 = average) and
// its pit crew's rating (before 2.0: 1, null, 1 and average).
public record TeamRatingSnapshot(double rating, TrackAdjustments trackAdjustments, double breakdownFactor, Long powertrainId, double tyreWear, double pitCrew) {
    public static final double AVERAGE_CREW = 1.5;

    public TeamRatingSnapshot {
        if(rating < 0.5 || rating > 2.5)
            throw new IllegalArgumentException("Rating must be between 0.5 and 2.5, inclusive");
        if(trackAdjustments == null)
            throw new IllegalArgumentException("Track adjustments must not be null");
        if(!(breakdownFactor > 0))
            throw new IllegalArgumentException("Breakdown factor must be positive");
        if(!(tyreWear > 0) || !(pitCrew >= CarParts.MIN && pitCrew <= CarParts.MAX))
            throw new IllegalArgumentException("Tyre wear must be positive and the pit crew from 0 to 3");
    }

    public TeamRatingSnapshot(double rating, TrackAdjustments trackAdjustments){
        this(rating, trackAdjustments, 1, null, 1, AVERAGE_CREW);
    }

    // The car this team races in a spec series: the common car (center) plus share of the team's
    // distance from it, to the hundredth, with no track specialties, average reliability and tyre
    // wear and the common powertrain; the pit crew is the team's own
    public TeamRatingSnapshot inSpecSeries(double share, double center){
        return new TeamRatingSnapshot(Math.round((center + share * (rating - center)) * 100.0) / 100.0, new TrackAdjustments(0, 0), 1, null, 1, pitCrew);
    }
}
