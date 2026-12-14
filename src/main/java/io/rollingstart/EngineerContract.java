package io.rollingstart;

// 2.0: a race engineer's contract with a team, for whole seasons. One ended early has its last
// season moved back and the reason kept; null means it runs, or ran, its full length. The salary is
// for each season; only organizations in Organization mode pay one (0 otherwise).
public record EngineerContract(long id, long engineerId, long teamId, int startSeason, int endSeason, End ended, long salary) {
    public enum End { DRIVER_LEFT, TEAM_GONE, NO_CAR, RETIRED, LET_GO }

    public EngineerContract {
        if(salary < 0)
            throw new IllegalArgumentException("A salary can't be negative");
        if(endSeason < startSeason)
            throw new IllegalArgumentException("A contract can't end before it starts");
    }

    public boolean covers(int season){
        return startSeason <= season && season <= endSeason;
    }
}
