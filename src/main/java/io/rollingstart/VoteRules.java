package io.rollingstart;

// 2.0, Organization mode: votes in the offseason. One vote per team that raced last season.
// Calendar changes and new teams need more than half, regulations regulationsNeed of the votes.
// Computer owners: each series gets calendarTries chances of calendarChance each of a calendar
// change being proposed and one chance of regulationChance of a regulation. A vote is how much
// the idea helps their teams, plus or minus up to `wobble`; a guess is "unsure" within `unsure`.
// A car shake-up, at most one in shakeUpYears seasons, moves each part shakeUpPull of the way to
// the series' average, plus or minus up to shakeUpLuck of that way.
// A team joining a running series pays it entryFee x the series' debt threshold.
// Each offseason a new series starts with newSeriesChance, until mostNewSeries x as many as there
// were without them (at least one) have.
// Ballots are kept for keepBallots seasons. Calendars stay from fewestRaces to mostRaces.
public record VoteRules(int calendarTries, double calendarChance, double regulationChance, double regulationsNeed, double wobble, double unsure,
                        int shakeUpYears, double shakeUpPull, double shakeUpLuck, double entryFee, int keepBallots, int fewestRaces, int mostRaces,
                        Double newSeriesChance, Double mostNewSeries) {
    private static final double NEW_SERIES = 0.10, MOST_NEW = 0.5;

    public VoteRules {
        if(newSeriesChance == null)   // test careers from the first build with votes
            newSeriesChance = NEW_SERIES;
        if(mostNewSeries == null)
            mostNewSeries = MOST_NEW;
        if(!(newSeriesChance >= 0 && newSeriesChance <= 1) || !(mostNewSeries >= 0))
            throw new IllegalArgumentException("Invalid rules for new series");
        for(double share : new double[]{calendarChance, regulationChance, regulationsNeed, shakeUpPull, shakeUpLuck, entryFee})
            if(!(share >= 0 && share <= 1))
                throw new IllegalArgumentException("Vote chances and shares must be from 0 to 1");
        if(calendarTries < 0 || !(wobble > 0) || !(unsure >= 0) || shakeUpYears < 1 || keepBallots < 1 || fewestRaces < 1 || mostRaces < fewestRaces || mostRaces > Season.MAX_WEEKENDS)
            throw new IllegalArgumentException("Invalid vote rules");
    }

    public static VoteRules defaults(){
        return new VoteRules(3, 0.5, 0.5, 2.0 / 3, 0.5, 0.25, 5, 0.5, 0.4, 0.10, 5, 5, 40, NEW_SERIES, MOST_NEW);
    }

    public VoteRules withoutProposals(){
        return new VoteRules(0, 0, 0, regulationsNeed, wobble, unsure, shakeUpYears, shakeUpPull, shakeUpLuck, entryFee, keepBallots, fewestRaces, mostRaces, 0.0, mostNewSeries);
    }
}
