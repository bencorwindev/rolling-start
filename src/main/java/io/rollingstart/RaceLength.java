package io.rollingstart;

// A pyramid's rule for how long its races are: either a set number of laps, or
// a set distance in metres, run as the fewest whole laps that cover it.
public record RaceLength(Kind kind, int value) {
    public enum Kind {
        LAPS,
        DISTANCE
    }

    public RaceLength {
        if(kind == null)
            throw new IllegalArgumentException("Race length kind must not be null");
        if(value < 1)
            throw new IllegalArgumentException("Race length must be at least 1");
    }

    public static RaceLength laps(int laps){
        return new RaceLength(Kind.LAPS, laps);
    }

    public static RaceLength distance(int metres){
        return new RaceLength(Kind.DISTANCE, metres);
    }

    // For user input: a distance in kilometres, stored in metres
    public static RaceLength distanceKm(double km){
        return distance(Distances.kmToMetres(km));
    }

    // Number of laps for a race at a track of the given length
    public int lapsFor(int trackLengthMetres){
        if(trackLengthMetres < 1)
            throw new IllegalArgumentException("Track length must be at least 1 metre");
        if(kind == Kind.LAPS)
            return value;
        return value / trackLengthMetres + (value % trackLengthMetres == 0 ? 0 : 1);   // round up to whole laps
    }

    @Override
    public String toString(){
        return kind == Kind.LAPS ? value + " laps" : Distances.formatKm(value);
    }
}
