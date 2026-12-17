package io.rollingstart;

// A driver's career totals. World caches the totals for closed seasons and adds
// the season in progress from its results; nothing here is saved.
// A start is any race the driver took part in (not DNQ or DNS); wins and podiums
// count classified positions only. 2.1: sprints count apart: their wins, podiums and
// poles have their own totals, and they add no starts or fastest laps; their points count.
public record CareerStats(int starts, int wins, int podiums, int poles, int fastestLaps, int points, int championships, int stageWins,
                          int sprintWins, int sprintPodiums, int sprintPoles) {
    public static final CareerStats NONE = new CareerStats(0, 0, 0, 0, 0, 0, 0, 0);

    public CareerStats(int starts, int wins, int podiums, int poles, int fastestLaps, int points, int championships){
        this(starts, wins, podiums, poles, fastestLaps, points, championships, 0);
    }

    public CareerStats(int starts, int wins, int podiums, int poles, int fastestLaps, int points, int championships, int stageWins){
        this(starts, wins, podiums, poles, fastestLaps, points, championships, stageWins, 0, 0, 0);
    }

    public CareerStats {
        if(starts < 0 || wins < 0 || podiums < 0 || poles < 0 || fastestLaps < 0 || points < 0 || championships < 0 || stageWins < 0
                || sprintWins < 0 || sprintPodiums < 0 || sprintPoles < 0)
            throw new IllegalArgumentException("Career stats must not be negative");
    }

    public CareerStats plus(RaceEntry entry){
        return plus(entry, false);
    }

    public CareerStats plus(RaceEntry entry, boolean sprint){
        boolean started = entry.status() != FinishStatus.DNQ && entry.status() != FinishStatus.DNS;
        boolean classified = entry.status().isClassified();
        int position = entry.position().orElse(0);
        boolean won = classified && position == 1, podium = classified && position <= 3;
        if(sprint)
            return new CareerStats(starts, wins, podiums, poles, fastestLaps, Math.addExact(points, entry.points()), championships, stageWins + entry.stageWins(),
                sprintWins + (won ? 1 : 0), sprintPodiums + (podium ? 1 : 0), sprintPoles + (entry.pole() ? 1 : 0));
        return new CareerStats(
            starts + (started ? 1 : 0),
            wins + (won ? 1 : 0),
            podiums + (podium ? 1 : 0),
            poles + (entry.pole() ? 1 : 0),
            fastestLaps + (entry.fastestLap() ? 1 : 0),
            Math.addExact(points, entry.points()),
            championships,
            stageWins + entry.stageWins(),
            sprintWins, sprintPodiums, sprintPoles);
    }

    public CareerStats plusChampionship(){
        return new CareerStats(starts, wins, podiums, poles, fastestLaps, points, championships + 1, stageWins, sprintWins, sprintPodiums, sprintPoles);
    }

    public CareerStats plus(CareerStats other){
        return new CareerStats(starts + other.starts, wins + other.wins, podiums + other.podiums, poles + other.poles,
            fastestLaps + other.fastestLaps, Math.addExact(points, other.points), championships + other.championships, stageWins + other.stageWins,
            sprintWins + other.sprintWins, sprintPodiums + other.sprintPodiums, sprintPoles + other.sprintPoles);
    }
}
