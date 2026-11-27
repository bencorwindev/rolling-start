package io.rollingstart;

import java.util.Optional;

// A driver's place in an organization's academy. No fixed length or salary;
// it lasts until one of the exit conditions. The join-age limit (23 or younger)
// needs the driver's birth year, so World checks it.
public class AcademyContract {
    private final long id;
    private final long driverId;
    private final long organizationId;
    private final int joinedSeason;
    private int exitSeason;
    private AcademyExitReason exitReason;

    AcademyContract(long id, long driverId, long organizationId, int joinedSeason){
        this.id = id;
        this.driverId = driverId;
        this.organizationId = organizationId;
        this.joinedSeason = joinedSeason;
    }

    void exit(int season, AcademyExitReason reason){
        if(exitReason != null)
            throw new IllegalStateException("Academy contract " + id + " has already ended");
        if(reason == null)
            throw new IllegalArgumentException("Exit reason must not be null");
        if(season < joinedSeason)
            throw new IllegalArgumentException("Exit season must not be before joined season");
        exitSeason = season;
        exitReason = reason;
    }

    // True if the driver is in the academy during this season (including their exit season)
    public boolean isActiveIn(int season){
        if(season < joinedSeason)
            return false;
        return exitReason == null || season <= exitSeason;
    }

    public boolean hasExited(){
        return exitReason != null;
    }

    @Override
    public String toString(){
        return "Academy contract " + id + ": driver " + driverId + ", organization " + organizationId + ", joined " + joinedSeason
            + (exitReason != null ? ", left " + exitSeason + " (" + exitReason.getDisplayName() + ")" : "");
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        AcademyContract contract = (AcademyContract) obj;
        return this.id == contract.getId();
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
    public long getOrganizationId(){
        return organizationId;
    }
    public int getJoinedSeason(){
        return joinedSeason;
    }
    public int getExitSeason(){
        return exitSeason;
    }
    // Present only once the driver has left
    public Optional<AcademyExitReason> getExitReason(){
        return Optional.ofNullable(exitReason);
    }
}
