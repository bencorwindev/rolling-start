package io.rollingstart;

// 2.0, Organization mode: what one of the player's teams (or the powertrain they build) had spent
// on it before a season, and how it went
public record Development(int season, Long teamId, Long powertrainId, DevelopmentArea area, long amount, Result result) {
    public enum Result { BREAKTHROUGH, GAIN, LITTLE }

    public Development {
        if(area == null || result == null || amount < 1 || (area == DevelopmentArea.POWERTRAIN ? powertrainId == null : teamId == null))
            throw new IllegalArgumentException("Invalid development");
    }
}
