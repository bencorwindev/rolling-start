package io.rollingstart;

import java.util.List;
import java.util.Optional;

// A race or reserve seat with one team. Natural expiry follows from endSeason;
// any earlier ending is recorded with terminate(). World checks contract
// lengths against Rules and everything that needs other objects (minimum salary
// for the tier, tier-1 only reserves, reserves per team, subsidizer owns the
// driver's academy place).
public class SeatContract {
    // An organization paying the gap between a driver's ask and the team's offer,
    // one amount per season of the contract.
    public record Subsidy(long organizationId, List<Long> amounts){
        public Subsidy{
            if(amounts == null || amounts.isEmpty())
                throw new IllegalArgumentException("Subsidy amounts must not be empty");
            for(Long amount : amounts){
                if(amount == null)
                    throw new IllegalArgumentException("Subsidy amounts cannot contain null values");
                if(amount < 0)
                    throw new IllegalArgumentException("Subsidy amounts cannot be negative");
            }
            amounts = List.copyOf(amounts);
        }
    }

    private final long id;
    private final long driverId;
    private final long teamId;
    private final ContractType type;
    private final int startSeason;
    private final int startRound;
    private final int endSeason;
    private final List<Long> salaries;
    private final boolean payDriver;
    private final boolean releaseClause;
    private final Subsidy subsidy;
    private int terminatedSeason;
    private int terminatedLastRound;
    private ContractEndReason endReason;

    // startRound is 1 for offseason signings and higher for mid-season replacements.
    // salaries holds one amount per season, startSeason through endSeason.
    SeatContract(long id, long driverId, long teamId, ContractType type, int startSeason, int startRound, int endSeason,
                        List<Long> salaries, boolean payDriver, boolean releaseClause, Optional<Subsidy> subsidy){
        this.id = id;
        this.driverId = driverId;
        this.teamId = teamId;
        if(type == null)
            throw new IllegalArgumentException("Contract type must not be null");
        this.type = type;
        if(startRound < 1)
            throw new IllegalArgumentException("Start round must be at least 1");
        if(endSeason < startSeason)
            throw new IllegalArgumentException("End season must not be before start season");
        int length = endSeason - startSeason + 1;
        this.startSeason = startSeason;
        this.startRound = startRound;
        this.endSeason = endSeason;
        if(salaries == null || salaries.size() != length)
            throw new IllegalArgumentException("There must be one salary per contract season");
        for(Long salary : salaries){
            if(salary == null)
                throw new IllegalArgumentException("Salaries cannot contain null values");
            if(salary < 0)
                throw new IllegalArgumentException("Salaries cannot be negative");
        }
        this.salaries = List.copyOf(salaries);
        if(type == ContractType.RESERVE && (payDriver || releaseClause))
            throw new IllegalArgumentException("Only race contracts can have pay driver status or a release clause");
        this.payDriver = payDriver;
        this.releaseClause = releaseClause;
        if(subsidy == null)
            throw new IllegalArgumentException("Subsidy must not be null; use Optional.empty() for none");
        if(subsidy.isPresent() && subsidy.get().amounts().size() != length)
            throw new IllegalArgumentException("There must be one subsidy amount per contract season");
        // A subsidy is the part of the salary the academy pays, so never more than the salary
        if(subsidy.isPresent())
            for(int i = 0; i < length; i++)
                if(subsidy.get().amounts().get(i) > salaries.get(i))
                    throw new IllegalArgumentException("A subsidy can't be more than that season's salary");
        this.subsidy = subsidy.orElse(null);
    }

    // Ends the contract early. lastRound is the last round of that season the
    // contract covered; 0 means it ended in the offseason before that season began.
    void terminate(int season, int lastRound, ContractEndReason reason){
        if(endReason != null)
            throw new IllegalStateException("Contract " + id + " has already ended");
        if(reason == null)
            throw new IllegalArgumentException("End reason must not be null");
        if(lastRound < 0)
            throw new IllegalArgumentException("Last round must not be negative");
        if(season < startSeason || (season == startSeason && lastRound < startRound - 1))
            throw new IllegalArgumentException("Contract cannot end before it starts");
        if(season > endSeason)
            throw new IllegalArgumentException("Contract cannot end after its end season");
        terminatedSeason = season;
        terminatedLastRound = lastRound;
        endReason = reason;
    }

    // Reverses a termination that was part of a signing that then failed
    void undoTermination(){
        terminatedSeason = 0;
        terminatedLastRound = 0;
        endReason = null;
    }

    // True if the contract covers this round of this season
    public boolean isActiveIn(int season, int round){
        if(season < startSeason || (season == startSeason && round < startRound))
            return false;
        if(endReason != null)
            return season < terminatedSeason || (season == terminatedSeason && round <= terminatedLastRound);
        return season <= endSeason;
    }

    public boolean isTerminated(){
        return endReason != null;
    }

    public int lengthInSeasons(){
        return endSeason - startSeason + 1;
    }

    public long salaryFor(int season){
        return salaries.get(seasonIndex(season));
    }

    public long subsidyFor(int season){
        int index = seasonIndex(season);
        return subsidy == null ? 0 : subsidy.amounts().get(index);
    }

    private int seasonIndex(int season){
        if(season < startSeason || season > endSeason)
            throw new IllegalArgumentException("Season " + season + " is outside the contract");
        return season - startSeason;
    }

    @Override
    public String toString(){
        return type.getDisplayName() + " contract " + id + ": driver " + driverId + ", team " + teamId + ", " + startSeason + " round " + startRound + " to " + endSeason
            + (endReason != null ? ", ended " + terminatedSeason + " after round " + terminatedLastRound + " (" + endReason.getDisplayName() + ")" : "");
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        SeatContract contract = (SeatContract) obj;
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
    public long getTeamId(){
        return teamId;
    }
    public ContractType getType(){
        return type;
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
    public List<Long> getSalaries(){
        return salaries;
    }
    public boolean isPayDriver(){
        return payDriver;
    }
    public boolean hasReleaseClause(){
        return releaseClause;
    }
    public Optional<Subsidy> getSubsidy(){
        return Optional.ofNullable(subsidy);
    }
    // Present only once terminated
    public Optional<ContractEndReason> getEndReason(){
        return Optional.ofNullable(endReason);
    }
    public int getTerminatedSeason(){
        return terminatedSeason;
    }
    public int getTerminatedLastRound(){
        return terminatedLastRound;
    }
}
