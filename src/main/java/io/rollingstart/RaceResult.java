package io.rollingstart;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

// The stored result of one race, with entries in listing order: finishers,
// classified DNFs, unclassified DNFs, DNS, DNQ, DSQ. Immutable once created.
// totalLaps is the race distance in laps, stored because the pyramid's race
// length rule can change later.
//
// The constructor checks only what the record can check about itself. Checks
// that need other objects (points against the scoring system, the fastest lap
// cutoff, entries against the round's lineups, drivers racing twice in a round)
// belong to the race validator and World.
public class RaceResult {
    private final long id;
    private final int season;
    private final int round;
    private final long seriesId;
    private final long trackId;
    private final long scoringSystemId;
    private final int totalLaps;
    private final List<RaceEntry> entries;

    RaceResult(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<RaceEntry> entries){
        this.id = id;
        this.season = season;
        if(round < 1)
            throw new IllegalArgumentException("Round must be at least 1");
        this.round = round;
        this.seriesId = seriesId;
        this.trackId = trackId;
        this.scoringSystemId = scoringSystemId;
        if(totalLaps < 1)
            throw new IllegalArgumentException("Total laps must be at least 1");
        this.totalLaps = totalLaps;
        if(entries == null || entries.isEmpty())
            throw new IllegalArgumentException("Entries must not be empty");
        for(RaceEntry entry : entries)
            if(entry == null)
                throw new IllegalArgumentException("Entries cannot contain null values");
        this.entries = List.copyOf(entries);
        checkDrivers();
        checkListingOrder();
        checkPositions();
        checkGrid();
        checkFastestLap();
        checkLapsAndTimes();
    }

    private void checkDrivers(){
        Set<Long> drivers = new HashSet<>();
        for(RaceEntry entry : entries)
            if(!drivers.add(entry.driverId()))
                throw new IllegalArgumentException("Driver " + entry.driverId() + " appears more than once");
    }

    // Statuses in listing order; within score-ordered statuses, race scores never rise
    private void checkListingOrder(){
        for(int i = 1; i < entries.size(); i++){
            RaceEntry previous = entries.get(i - 1);
            RaceEntry current = entries.get(i);
            int statusOrder = previous.status().compareTo(current.status());
            if(statusOrder > 0)
                throw new IllegalArgumentException("Entries must be listed in finish status order");
            if(statusOrder == 0 && current.status().ordersByScore()
                    && current.raceScore().getAsDouble() > previous.raceScore().getAsDouble())
                throw new IllegalArgumentException("Entries with the same status must be listed by race score");
        }
    }

    // Positioned entries come first (guaranteed by status order) and run 1 to N
    private void checkPositions(){
        int expected = 1;
        for(RaceEntry entry : entries){
            if(entry.position().isPresent()){
                if(entry.position().getAsInt() != expected)
                    throw new IllegalArgumentException("Race positions must run from 1 without gaps or repeats");
                expected++;
            }
        }
    }

    // Grid positions of everyone who qualified run 1 to M once each, in qualifying score order
    private void checkGrid(){
        List<RaceEntry> qualified = new ArrayList<>();
        for(RaceEntry entry : entries)
            if(entry.gridPosition().isPresent())
                qualified.add(entry);
        qualified.sort((a, b) -> Integer.compare(a.gridPosition().getAsInt(), b.gridPosition().getAsInt()));
        for(int i = 0; i < qualified.size(); i++){
            if(qualified.get(i).gridPosition().getAsInt() != i + 1)
                throw new IllegalArgumentException("Grid positions must run from 1 without gaps or repeats");
            if(i > 0 && qualified.get(i).qualifyingScore() > qualified.get(i - 1).qualifyingScore())
                throw new IllegalArgumentException("Grid must be in qualifying score order");
        }
    }

    private void checkFastestLap(){
        int holders = 0;
        for(RaceEntry entry : entries)
            if(entry.fastestLap())
                holders++;
        if(holders > 1)
            throw new IllegalArgumentException("At most one driver can have fastest lap");
    }

    // The leader runs the full distance; lapped finishers and DNFs run fewer laps.
    // Finishers are listed by laps (most first), then by time within the same lap
    // count, and nobody takes the flag before the leader.
    private void checkLapsAndTimes(){
        RaceEntry leader = null;
        RaceEntry previousFinisher = null;
        for(RaceEntry entry : entries){
            if(entry.lapsCompleted().isEmpty())
                continue;
            int laps = entry.lapsCompleted().getAsInt();
            if(laps > totalLaps)
                throw new IllegalArgumentException("No driver can complete more than " + totalLaps + " laps");
            boolean dnf = entry.status() == FinishStatus.DNF_CLASSIFIED || entry.status() == FinishStatus.DNF_NOT_CLASSIFIED;
            if(dnf && laps >= totalLaps)
                throw new IllegalArgumentException("A DNF cannot complete the full race distance");
            if(entry.status() != FinishStatus.FINISHED)
                continue;
            long time = entry.raceTimeMillis().getAsLong();
            if(leader == null){
                if(laps != totalLaps)
                    throw new IllegalArgumentException("The leader must complete the full race distance");
                leader = entry;
            }
            else{
                int previousLaps = previousFinisher.lapsCompleted().getAsInt();
                if(laps > previousLaps)
                    throw new IllegalArgumentException("Finishers must be listed by laps completed");
                if(laps == previousLaps && time < previousFinisher.raceTimeMillis().getAsLong())
                    throw new IllegalArgumentException("Finishers on the same lap must be listed by race time");
                if(time < leader.raceTimeMillis().getAsLong())
                    throw new IllegalArgumentException("No finisher can take the flag before the leader");
            }
            previousFinisher = entry;
        }
    }

    // Laps behind the leader for a finisher (0 on the lead lap); used to label lapped cars
    public int lapsDown(RaceEntry entry){
        if(entry.lapsCompleted().isEmpty())
            throw new IllegalArgumentException("Driver " + entry.driverId() + " did not race");
        return totalLaps - entry.lapsCompleted().getAsInt();
    }

    public Optional<RaceEntry> entryFor(long driverId){
        for(RaceEntry entry : entries)
            if(entry.driverId() == driverId)
                return Optional.of(entry);
        return Optional.empty();
    }

    // Empty only when nobody qualified
    public Optional<RaceEntry> poleSitter(){
        return entries.stream().filter(RaceEntry::pole).findFirst();
    }

    // Empty when nobody holds it (e.g. the holder finished outside the cutoff)
    public Optional<RaceEntry> fastestLapHolder(){
        return entries.stream().filter(RaceEntry::fastestLap).findFirst();
    }

    // Empty when nobody was classified
    public Optional<RaceEntry> winner(){
        RaceEntry first = entries.get(0);
        return first.status().isClassified() ? Optional.of(first) : Optional.empty();
    }

    @Override
    public String toString(){
        return "Race " + id + ": series " + seriesId + ", " + season + " round " + round + ", track " + trackId + ", " + totalLaps + " laps, " + entries.size() + " entries";
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        RaceResult result = (RaceResult) obj;
        return this.id == result.getId();
    }
    @Override
    public int hashCode(){
        return Long.hashCode(id);
    }

    // Accessor methods below
    public long getId(){
        return id;
    }
    public int getSeason(){
        return season;
    }
    public int getRound(){
        return round;
    }
    public long getSeriesId(){
        return seriesId;
    }
    public long getTrackId(){
        return trackId;
    }
    public long getScoringSystemId(){
        return scoringSystemId;
    }
    public int getTotalLaps(){
        return totalLaps;
    }
    public List<RaceEntry> getEntries(){
        return entries;
    }
}
