package io.rollingstart;

// A team's rating and car specialties as they stood at the start of a season.
public record TeamRatingSnapshot(double rating, TrackAdjustments trackAdjustments) {
    public TeamRatingSnapshot {
        if(rating < 0.5 || rating > 2.5)
            throw new IllegalArgumentException("Rating must be between 0.5 and 2.5, inclusive");
        if(trackAdjustments == null)
            throw new IllegalArgumentException("Track adjustments must not be null");
    }
}
