package io.rollingstart;

// How long a race is: a set number of laps; a set distance in metres, run as the
// fewest whole laps that cover it (entered and shown in km, or in miles); or a set time in minutes, run as the whole laps
// an average leader completes in it (the lap time comes from TimingRules).
public record RaceLength(Kind kind, int value) {
    public enum Kind {
        LAPS,
        DISTANCE,
        MILES,   // a distance like DISTANCE, still stored in metres, but entered and shown in miles
        TIME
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

    // For user input: a distance in miles, stored in metres
    public static RaceLength miles(double miles){
        return new RaceLength(Kind.MILES, Distances.milesToMetres(miles));
    }

    public static RaceLength minutes(int minutes){
        return new RaceLength(Kind.TIME, minutes);
    }

    // For user input: a time in hours, stored in minutes
    public static RaceLength hours(double hours){
        return minutes((int) Math.round(hours * 60));
    }

    // Number of laps for a race of laps or distance at a track of the given length
    public int lapsFor(int trackLengthMetres){
        if(kind == Kind.TIME)
            throw new IllegalArgumentException("A timed race needs the average lap time");
        return lapsFor(trackLengthMetres, 1);
    }

    // Number of laps at a track of the given length, where an average lap takes lapMillis;
    // a timed race runs the whole laps that fit in its time, and at least one
    public int lapsFor(int trackLengthMetres, double lapMillis){
        if(trackLengthMetres < 1)
            throw new IllegalArgumentException("Track length must be at least 1 metre");
        if(!(lapMillis > 0))
            throw new IllegalArgumentException("Lap time must be positive");
        return switch(kind){
            case LAPS -> value;
            case DISTANCE -> value / trackLengthMetres + (value % trackLengthMetres == 0 ? 0 : 1);   // round up to whole laps
            // Mile tracks are kept to the nearest metre (2.5 miles is 4023.36 m, kept as 4023), so each lap may
            // be up to half a metre longer than stored: 500 miles at Daytona is 200 laps, not 201
            case MILES -> (int) Math.ceil(value / (trackLengthMetres + 0.5));
            case TIME -> (int) Math.max(1, Math.floor(value * 60_000.0 / lapMillis + 1e-9));   // a lap ending on the hour counts
        };
    }

    @Override
    public String toString(){
        return switch(kind){
            case LAPS -> value + " laps";
            case DISTANCE -> Distances.formatKm(value);
            case MILES -> Distances.formatMiles(value);
            case TIME -> value % 60 == 0 ? (value / 60) + (value == 60 ? " hour" : " hours") : value >= 60 ? (value / 60) + " h " + (value % 60) + " min" : value + " minutes";
        };
    }
}
