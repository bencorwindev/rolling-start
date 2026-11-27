package io.rollingstart;

// One row of a championship table: a driver or team ID and its points.
public record Standing(long id, int points) {
    public Standing {
        if(points < 0)
            throw new IllegalArgumentException("Points must not be negative");
    }
}
