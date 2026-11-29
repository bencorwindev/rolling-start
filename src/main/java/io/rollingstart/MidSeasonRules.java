package io.rollingstart;

// Mid-season drops. A race driver is at risk once at least dropAfterShare of
// their series' races have run, while more than noDropFinalRounds remain, if their
// live championship position is the career underperformance gap or more below
// expected and they raced for the team last season. Each at-risk driver is dropped
// with dropChance before a round (times noPipelineFactor if the team has no
// available reserve or academy driver); at most one drop per team per season.
//
// Guest entries (1.2): before a race open to guests, each team whose own series has
// the weekend off rolls guestChance × (1 - guestPrestigeWeight + guestPrestigeWeight ×
// its series' weight: pyramid prestige × tier score) to enter one car, if its
// organization isn't in debt.
public record MidSeasonRules(double dropChance, double noPipelineFactor, double dropAfterShare, int noDropFinalRounds, double guestChance, double guestPrestigeWeight) {
    public MidSeasonRules(double dropChance, double noPipelineFactor, double dropAfterShare, int noDropFinalRounds){
        this(dropChance, noPipelineFactor, dropAfterShare, noDropFinalRounds, 0.1, 0.5);
    }

    public MidSeasonRules {
        if(!(guestChance >= 0 && guestChance <= 1) || !(guestPrestigeWeight >= 0 && guestPrestigeWeight <= 1))
            throw new IllegalArgumentException("Guest chance and prestige weight must be between 0 and 1");
        if(!(dropChance >= 0 && dropChance <= 1) || !(noPipelineFactor >= 0 && noPipelineFactor <= 1))
            throw new IllegalArgumentException("Drop chance and pipeline factor must be between 0 and 1");
        if(!(dropAfterShare >= 0 && dropAfterShare <= 1))
            throw new IllegalArgumentException("Drop-after share must be between 0 and 1");
        if(noDropFinalRounds < 0)
            throw new IllegalArgumentException("Final rounds without drops must not be negative");
    }

    public static MidSeasonRules defaults(){
        return new MidSeasonRules(0.05, 0.5, 1.0 / 3, 2, 0.1, 0.5);   // guests: 10% (Ben)
    }
}
