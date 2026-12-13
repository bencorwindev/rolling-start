package io.rollingstart;

// Cosmetic race times, driven by the scores. Lap time comes from the track's
// length and an average race speed for its type, scaled down for each tier below
// tier 1. Ovals shorter than ovalFullSpeedLengthMetres are slower: their speed is
// multiplied by (length / ovalFullSpeedLengthMetres) ^ ovalShortTrackExponent, so
// with the defaults a 0.847 km short track (Martinsville) runs at about half speed. The gap between consecutive finishers is gapFactor of the leader's time
// for each 100% of score difference (relative to the winner's score), varied by
// up to gapVariation either way and never under a random minimum interval. The
// leader's time varies by up to leaderTimeVariation. Classified DNFs retire from
// classifiedDnfFromShare of the distance onward; unclassified DNFs before it.
public record TimingRules(
        double ovalSpeedKmh,
        double roadSpeedKmh,
        double streetSpeedKmh,
        double tierSpeedStep,            // 0.03 = each tier below tier 1 is 3% slower than the one above
        int ovalFullSpeedLengthMetres,
        double ovalShortTrackExponent,
        double gapFactor,
        double gapVariation,
        double minIntervalSeconds,
        double maxIntervalSeconds,
        double leaderTimeVariation,
        double classifiedDnfFromShare,
        double kartSpeedFactor,          // 1.3: karts and motorbikes race at this share of a car's speed
        double motorbikeSpeedFactor) {

    public TimingRules(double ovalSpeedKmh, double roadSpeedKmh, double streetSpeedKmh, double tierSpeedStep, int ovalFullSpeedLengthMetres, double ovalShortTrackExponent,
                       double gapFactor, double gapVariation, double minIntervalSeconds, double maxIntervalSeconds, double leaderTimeVariation, double classifiedDnfFromShare){
        this(ovalSpeedKmh, roadSpeedKmh, streetSpeedKmh, tierSpeedStep, ovalFullSpeedLengthMetres, ovalShortTrackExponent, gapFactor, gapVariation, minIntervalSeconds,
            maxIntervalSeconds, leaderTimeVariation, classifiedDnfFromShare, DEFAULT_KART_SPEED, DEFAULT_MOTORBIKE_SPEED);
    }

    public static final double DEFAULT_KART_SPEED = 0.35, DEFAULT_MOTORBIKE_SPEED = 0.8;

    public TimingRules {
        if(!(ovalSpeedKmh > 0 && roadSpeedKmh > 0 && streetSpeedKmh > 0))
            throw new IllegalArgumentException("Speeds must be positive");
        if(!(tierSpeedStep >= 0 && tierSpeedStep < 1))
            throw new IllegalArgumentException("Tier speed step must be from 0 to below 1");
        if(ovalFullSpeedLengthMetres < 1)
            throw new IllegalArgumentException("Oval full-speed length must be positive");
        if(!(ovalShortTrackExponent >= 0 && ovalShortTrackExponent <= 1))
            throw new IllegalArgumentException("Short oval exponent must be between 0 and 1");
        if(!(gapFactor >= 0))
            throw new IllegalArgumentException("Gap factor must not be negative");
        if(!(gapVariation >= 0 && gapVariation < 1))
            throw new IllegalArgumentException("Gap variation must be from 0 to below 1");
        if(!(minIntervalSeconds > 0 && maxIntervalSeconds >= minIntervalSeconds))
            throw new IllegalArgumentException("Minimum interval must be positive and no more than the maximum");
        if(!(leaderTimeVariation >= 0 && leaderTimeVariation < 1))
            throw new IllegalArgumentException("Leader time variation must be from 0 to below 1");
        if(!(classifiedDnfFromShare > 0 && classifiedDnfFromShare < 1))
            throw new IllegalArgumentException("Classified DNF share must be between 0 and 1");
        if(!(kartSpeedFactor > 0 && kartSpeedFactor <= 2 && motorbikeSpeedFactor > 0 && motorbikeSpeedFactor <= 2))
            throw new IllegalArgumentException("Kart and motorbike speed factors must be above 0 and at most 2");
    }

    // A discipline's share of a car's speed
    public double speedFactor(Discipline discipline){
        return switch(Discipline.orCar(discipline)){
            case CAR -> 1.0;
            case KART -> kartSpeedFactor;
            case MOTORBIKE -> motorbikeSpeedFactor;
        };
    }

    public static TimingRules defaults(){
        return new TimingRules(280, 210, 160, 0.03, 4000, 0.45, 0.11, 0.20,   // 1.3.1: gapFactor 0.11 (was 0.05), as scores now spread ~2.1x less
             0.1, 0.5, 0.02, 0.75, DEFAULT_KART_SPEED, DEFAULT_MOTORBIKE_SPEED);
    }

    // Average race speed for a track of this type and length in a series of this tier
    public double speedKmh(TrackType type, int trackLengthMetres, int tier){
        if(type == null)
            throw new IllegalArgumentException("Track type must not be null");
        if(trackLengthMetres < 1)
            throw new IllegalArgumentException("Track length must be positive");
        if(tier < 1)
            throw new IllegalArgumentException("Tier must be at least 1");
        double base = switch(type){
            case OVAL -> ovalSpeedKmh * Math.pow(Math.min(1.0, (double) trackLengthMetres / ovalFullSpeedLengthMetres), ovalShortTrackExponent);
            case ROAD -> roadSpeedKmh;
            case STREET -> streetSpeedKmh;
        };
        return base * Math.pow(1 - tierSpeedStep, tier - 1);
    }

    // Average lap time in milliseconds before any variation
    public double lapMillis(int trackLengthMetres, TrackType type, int tier){
        return trackLengthMetres / (speedKmh(type, trackLengthMetres, tier) / 3.6) * 1000.0;
    }

    // First lap a classified DNF may retire on (the fewest laps it completes)
    public int classifiedDnfMinLaps(int totalLaps){
        if(totalLaps < 1)
            throw new IllegalArgumentException("Total laps must be at least 1");
        return Math.min((int) Math.ceil(classifiedDnfFromShare * totalLaps), totalLaps - 1);
    }
}
