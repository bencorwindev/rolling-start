package io.rollingstart;

// A driver's career totals. World caches the totals for closed seasons and adds
// the season in progress from its results; nothing here is saved.
// A start is any race the driver took part in (not DNQ or DNS); wins and podiums
// count classified positions only.
public record CareerStats(int starts, int wins, int podiums, int poles, int fastestLaps, int points, int championships, int stageWins) {
    public static final CareerStats NONE = new CareerStats(0, 0, 0, 0, 0, 0, 0, 0);

    public CareerStats(int starts, int wins, int podiums, int poles, int fastestLaps, int points, int championships){
        this(starts, wins, podiums, poles, fastestLaps, points, championships, 0);
    }

    public CareerStats {
        if(starts < 0 || wins < 0 || podiums < 0 || poles < 0 || fastestLaps < 0 || points < 0 || championships < 0 || stageWins < 0)
            throw new IllegalArgumentException("Career stats must not be negative");
    }

    public CareerStats plus(RaceEntry entry){
        boolean started = entry.status() != FinishStatus.DNQ && entry.status() != FinishStatus.DNS;
        boolean classified = entry.status().isClassified();
        int position = entry.position().orElse(0);
        return new CareerStats(
            starts + (started ? 1 : 0),
            wins + (classified && position == 1 ? 1 : 0),
            podiums + (classified && position <= 3 ? 1 : 0),
            poles + (entry.pole() ? 1 : 0),
            fastestLaps + (entry.fastestLap() ? 1 : 0),
            Math.addExact(points, entry.points()),
            championships,
            stageWins + entry.stageWins());
    }

    public CareerStats plusChampionship(){
        return new CareerStats(starts, wins, podiums, poles, fastestLaps, points, championships + 1, stageWins);
    }

    public CareerStats plus(CareerStats other){
        return new CareerStats(starts + other.starts, wins + other.wins, podiums + other.podiums, poles + other.poles,
            fastestLaps + other.fastestLaps, Math.addExact(points, other.points), championships + other.championships, stageWins + other.stageWins);
    }
}
