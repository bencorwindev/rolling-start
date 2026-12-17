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
    private final List<Integer> stageEndLaps;   // the lap each stage before the finish ends on; empty without stages
    private final List<RaceEntry> entries;
    private final RaceConditions conditions;   // 2.0
    private final boolean sprint;              // 2.1: a sprint (see RaceFormat); its wins, podiums and poles count apart
    private final int reversedGrid;            // 2.1: a sprint's top qualifiers start in reverse order

    RaceResult(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<RaceEntry> entries){
        this(id, season, round, seriesId, trackId, scoringSystemId, totalLaps, List.of(), entries);
    }

    RaceResult(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<Integer> stageEndLaps, List<RaceEntry> entries){
        this(id, season, round, seriesId, trackId, scoringSystemId, totalLaps, stageEndLaps, entries, RaceConditions.CLEAR);
    }

    RaceResult(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<Integer> stageEndLaps, List<RaceEntry> entries, RaceConditions conditions){
        this(id, season, round, seriesId, trackId, scoringSystemId, totalLaps, stageEndLaps, entries, conditions, false, 0);
    }

    RaceResult(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<Integer> stageEndLaps, List<RaceEntry> entries, RaceConditions conditions,
               boolean sprint, int reversedGrid){
        if(reversedGrid < 0 || (reversedGrid > 0 && !sprint))
            throw new IllegalArgumentException("Only a sprint's grid can be reversed");
        this.sprint = sprint;
        this.reversedGrid = reversedGrid;
        this.conditions = conditions == null ? RaceConditions.CLEAR : conditions;
        if(!this.conditions.fits(totalLaps))
            throw new IllegalArgumentException("The weather and safety cars must fall within the race");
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
        if(stageEndLaps == null || stageEndLaps.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("Stage ends must not be null");
        int previous = 0;
        for(int end : stageEndLaps){
            if(end <= previous || end >= totalLaps)
                throw new IllegalArgumentException("Stages must end on rising laps before the finish");
            previous = end;
        }
        this.stageEndLaps = List.copyOf(stageEndLaps);
        if(entries == null || entries.isEmpty())
            throw new IllegalArgumentException("Entries must not be empty");
        for(RaceEntry entry : entries)
            if(entry == null)
                throw new IllegalArgumentException("Entries cannot contain null values");
        this.entries = List.copyOf(entries);
        checkCrews();
        checkDrivers();
        checkListingOrder();
        checkPositions();
        checkGrid();
        checkFastestLap();
        checkLapsAndTimes();
        for(RaceEntry entry : this.entries)
            if(entry.status() != FinishStatus.DNQ && entry.stageRolls().size() != this.stageEndLaps.size())
                throw new IllegalArgumentException("Every starter needs a result for each of the " + this.stageEndLaps.size() + " stages");
    }

    // The weather, safety cars and red flags (2.0)
    public RaceConditions getConditions(){
        return conditions;
    }

    public List<Integer> getStageEndLaps(){
        return stageEndLaps;
    }

    // Who led at the end of each stage before the finish
    public List<Optional<RaceEntry>> stageWinners(){
        List<Optional<RaceEntry>> winners = new ArrayList<>();
        for(int k = 0; k < stageEndLaps.size(); k++){
            int stage = k;
            winners.add(entries.stream().filter(e -> e.stagePositions().size() > stage && e.stagePositions().get(stage) == 1).findFirst());
        }
        return winners;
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
    // Shared cars: a car's crew is listed together and shares every race fact
    private void checkCrews(){
        Set<String> seen = new HashSet<>();
        for(int i = 0; i < entries.size(); i++){
            RaceEntry entry = entries.get(i);
            if(entry.car() == 0)
                continue;
            boolean continues = i > 0 && entry.sameCar(entries.get(i - 1));
            if(!continues && !seen.add(entry.teamId() + ":" + entry.car()))
                throw new IllegalArgumentException("A car's crew must be listed together");
            if(continues && !sameRace(entry, entries.get(i - 1)))
                throw new IllegalArgumentException("A car's crew shares its result");
        }
    }

    private static boolean sameRace(RaceEntry a, RaceEntry b){
        return a.qualifyingRoll() == b.qualifyingRoll() && a.qualifyingScore() == b.qualifyingScore() && a.gridPosition().equals(b.gridPosition())
            && a.raceRoll().equals(b.raceRoll()) && a.gridBonusPercent().equals(b.gridBonusPercent()) && a.raceScore().equals(b.raceScore())
            && a.lapsCompleted().equals(b.lapsCompleted()) && a.raceTimeMillis().equals(b.raceTimeMillis()) && a.status() == b.status()
            && a.position().equals(b.position()) && a.points() == b.points() && a.pole() == b.pole() && a.fastestLap() == b.fastestLap()
            && a.stageRolls().equals(b.stageRolls()) && a.stagePositions().equals(b.stagePositions()) && a.stagePoints() == b.stagePoints() && a.stints().equals(b.stints()) && a.restartRolls().equals(b.restartRolls());
    }

    // One entry per car (the first of each crew), in listing order
    public List<RaceEntry> carLeads(){
        List<RaceEntry> leads = new ArrayList<>();
        for(int i = 0; i < entries.size(); i++)
            if(i == 0 || !entries.get(i).sameCar(entries.get(i - 1)))
                leads.add(entries.get(i));
        return leads;
    }

    // Everyone in the entry's car (just the entry without shared cars)
    public List<RaceEntry> crewOf(RaceEntry entry){
        if(entry.car() == 0)
            return List.of(entry);
        return entries.stream().filter(e -> e == entry || e.sameCar(entry)).toList();
    }

    private void checkPositions(){
        int expected = 1;
        for(RaceEntry entry : carLeads()){
            if(entry.position().isPresent()){
                if(entry.position().getAsInt() != expected)
                    throw new IllegalArgumentException("Race positions must run from 1 without gaps or repeats");
                expected++;
            }
        }
    }

    public boolean isSprint(){
        return sprint;
    }
    public int getReversedGrid(){
        return reversedGrid;
    }

    // The grid place for each qualifying place (1-based): the same, except that a reversed grid
    // turns the first min(reversedGrid, starters) round
    public static int gridFor(int qualifyingPlace, int reversedGrid, int starters){
        int reversed = Math.min(reversedGrid, starters);
        return qualifyingPlace <= reversed ? reversed + 1 - qualifyingPlace : qualifyingPlace;
    }

    // Grid positions of everyone who qualified run 1 to M once each, in qualifying score order
    // (2.1: with a reversed grid, the order from qualifying is what's reversed)
    private void checkGrid(){
        List<RaceEntry> qualified = new ArrayList<>();
        for(RaceEntry entry : carLeads())
            if(entry.gridPosition().isPresent())
                qualified.add(entry);
        qualified.sort((a, b) -> Integer.compare(a.gridPosition().getAsInt(), b.gridPosition().getAsInt()));
        for(int i = 0; i < qualified.size(); i++)
            if(qualified.get(i).gridPosition().getAsInt() != i + 1)
                throw new IllegalArgumentException("Grid positions must run from 1 without gaps or repeats");
        RaceEntry[] byQualifying = new RaceEntry[qualified.size()];
        for(RaceEntry e : qualified){
            int place = e.gridPosition().getAsInt();   // gridFor is its own inverse
            byQualifying[gridFor(place, reversedGrid, qualified.size()) - 1] = e;
        }
        for(int i = 1; i < byQualifying.length; i++)
            if(byQualifying[i].qualifyingScore() > byQualifying[i - 1].qualifyingScore())
                throw new IllegalArgumentException("Grid must be in qualifying score order" + (reversedGrid > 0 ? ", its top " + reversedGrid + " reversed" : ""));
    }

    private void checkFastestLap(){
        int holders = 0;
        for(RaceEntry entry : carLeads())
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
            if(!entry.stints().isEmpty()){
                int covered = entry.stints().stream().mapToInt(Stint::laps).sum();
                boolean whole = entry.status() == FinishStatus.FINISHED || entry.status() == FinishStatus.DSQ;
                if(covered != (whole ? totalLaps : laps))
                    throw new IllegalArgumentException("Driver " + entry.driverId() + "'s stints must cover the laps of their race");
            }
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

    // 2.1: the winner of a race that isn't a sprint; sprint wins count apart
    public Optional<RaceEntry> raceWinner(){
        return sprint ? Optional.empty() : winner();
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
