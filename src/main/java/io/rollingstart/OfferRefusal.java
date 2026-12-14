package io.rollingstart;

// 2.0: a driver turned their own organization's offer for next season down. offseason: at
// re-signing rather than during the season; racesRun: in their series when they last refused.
public record OfferRefusal(long driverId, int season, boolean offseason, int times, int racesRun) {
    public OfferRefusal {
        if(times < 1 || racesRun < 0)
            throw new IllegalArgumentException("Invalid offer refusal");
    }
}
