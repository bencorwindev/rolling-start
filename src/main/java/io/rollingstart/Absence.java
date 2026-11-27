package io.rollingstart;

import java.util.OptionalLong;

// A period when a driver cannot race, from the first missed round to the last.
// Injuries and illnesses can carry over into later seasons and can happen to
// drivers without a team. Checking rounds against calendars is done by World.
public class Absence {
    private final long id;
    private final long driverId;
    private final long teamId;
    private final boolean hasTeam;
    private final int startSeason;
    private final int startRound;
    private final int endSeason;
    private final int endRound;
    private final AbsenceReason reason;

    Absence(long id, long driverId, OptionalLong teamId, int startSeason, int startRound, int endSeason, int endRound, AbsenceReason reason){
        this.id = id;
        this.driverId = driverId;
        if(teamId == null)
            throw new IllegalArgumentException("Team ID must not be null; use OptionalLong.empty() for none");
        this.hasTeam = teamId.isPresent();
        this.teamId = teamId.orElse(0);
        if(reason == null)
            throw new IllegalArgumentException("Reason must not be null");
        this.reason = reason;
        if(startRound < 1 || endRound < 1)
            throw new IllegalArgumentException("Rounds must be at least 1");
        if(endSeason < startSeason || (endSeason == startSeason && endRound < startRound))
            throw new IllegalArgumentException("Absence must not end before it starts");
        if(reason == AbsenceReason.CALL_UP && !hasTeam)
            throw new IllegalArgumentException("A call-up needs the driver's own team");
        if(reason == AbsenceReason.CALL_UP && endSeason != startSeason)
            throw new IllegalArgumentException("A call-up cannot carry over into another season");
        this.startSeason = startSeason;
        this.startRound = startRound;
        this.endSeason = endSeason;
        this.endRound = endRound;
    }

    // True if the driver misses this round of this season
    public boolean covers(int season, int round){
        boolean afterStart = season > startSeason || (season == startSeason && round >= startRound);
        boolean beforeEnd = season < endSeason || (season == endSeason && round <= endRound);
        return afterStart && beforeEnd;
    }

    public boolean carriesOver(){
        return endSeason > startSeason;
    }

    @Override
    public String toString(){
        return reason.getDisplayName() + " " + id + ": driver " + driverId + (hasTeam ? ", team " + teamId : ", no team")
            + ", " + startSeason + " round " + startRound + " to " + endSeason + " round " + endRound;
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        Absence absence = (Absence) obj;
        return this.id == absence.getId();
    }
    @Override
    public int hashCode(){
        return Long.hashCode(id);
    }

    // Accessor methods below
    public long getId(){
        return id;
    }
    public long getDriverId(){
        return driverId;
    }
    // Empty for a driver without a team
    public OptionalLong getTeamId(){
        return hasTeam ? OptionalLong.of(teamId) : OptionalLong.empty();
    }
    public int getStartSeason(){
        return startSeason;
    }
    public int getStartRound(){
        return startRound;
    }
    public int getEndSeason(){
        return endSeason;
    }
    public int getEndRound(){
        return endRound;
    }
    public AbsenceReason getReason(){
        return reason;
    }
}
