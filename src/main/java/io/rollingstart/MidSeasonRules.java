package io.rollingstart;

// Mid-season drops. A race driver is at risk once at least dropAfterShare of
// their series' races have run, while more than noDropFinalRounds remain, if their
// live championship position is the career underperformance gap or more below
// expected and they raced for the team last season. Each at-risk driver is dropped
// with dropChance before a round (times noPipelineFactor if the team has no
// available reserve or academy driver); at most one drop per team per season.
public record MidSeasonRules(double dropChance, double noPipelineFactor, double dropAfterShare, int noDropFinalRounds) {
    public MidSeasonRules {
        if(!(dropChance >= 0 && dropChance <= 1) || !(noPipelineFactor >= 0 && noPipelineFactor <= 1))
            throw new IllegalArgumentException("Drop chance and pipeline factor must be between 0 and 1");
        if(!(dropAfterShare >= 0 && dropAfterShare <= 1))
            throw new IllegalArgumentException("Drop-after share must be between 0 and 1");
        if(noDropFinalRounds < 0)
            throw new IllegalArgumentException("Final rounds without drops must not be negative");
    }

    public static MidSeasonRules defaults(){
        return new MidSeasonRules(0.05, 0.5, 1.0 / 3, 2);
    }
}
