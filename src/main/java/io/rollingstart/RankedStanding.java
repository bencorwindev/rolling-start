package io.rollingstart;

// A row of a live championship table. Drivers or teams still exactly level after
// countback share a position (1, 2, 2, 4); the random draw happens only when the
// season closes.
public record RankedStanding(long id, int points, int position) {
    public RankedStanding {
        if(points < 0)
            throw new IllegalArgumentException("Points must not be negative");
        if(position < 1)
            throw new IllegalArgumentException("Position must be at least 1");
    }
}
