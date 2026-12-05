package io.rollingstart;

// A team's rating and car specialties as they stood at the start of a season.
public record TeamRatingSnapshot(double rating, TrackAdjustments trackAdjustments) {
    public TeamRatingSnapshot {
        if(rating < 0.5 || rating > 2.5)
            throw new IllegalArgumentException("Rating must be between 0.5 and 2.5, inclusive");
        if(trackAdjustments == null)
            throw new IllegalArgumentException("Track adjustments must not be null");
    }

    // The car this team races in a spec series: the common car (center) plus share of the team's
    // distance from it, to the hundredth, with no track specialties
    public TeamRatingSnapshot inSpecSeries(double share, double center){
        return new TeamRatingSnapshot(Math.round((center + share * (rating - center)) * 100.0) / 100.0, new TrackAdjustments(0, 0));
    }
}
