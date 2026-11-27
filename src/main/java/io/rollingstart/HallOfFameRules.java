package io.rollingstart;

// Hall of fame scoring. Each achievement earns its points times the race's or
// title's series weight (pyramid prestige x the market's tier score), so the top
// tier of the top pyramid counts in full. Retired drivers at or above the
// threshold are inducted in the offseason they retire.
public record HallOfFameRules(double championship, double win, double podium, double pole, double fastestLap, double threshold) {
    public HallOfFameRules {
        for(double value : new double[]{championship, win, podium, pole, fastestLap, threshold})
            if(!(value >= 0))
                throw new IllegalArgumentException("Hall of fame points must not be negative");
    }

    // A championship 15, a win 3, a 2nd or 3rd place 1, a pole 0.5, a fastest lap 0.25; in at 50
    public static HallOfFameRules defaults(){
        return new HallOfFameRules(15, 3, 1, 0.5, 0.25, 50);
    }
}
