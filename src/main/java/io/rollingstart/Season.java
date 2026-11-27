package io.rollingstart;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

// One year of racing across every series. Round N of every series runs
// together; a series with fewer races simply has none in the later rounds.
//
// Fixed at the start: calendars (each series' track IDs in round order) and a
// snapshot of every driver's and team's rating. Driver track adjustments never
// change, so they are not snapshotted. Recorded at the close: each series' final
// standings. Which rounds have run follows from the stored RaceResults.
// Checks that need other objects (every active series has a calendar, IDs exist)
// belong to World.
public class Season {
    private final long id;
    private final int year;
    private final Map<Long, List<Long>> calendars;
    private final Map<Long, Double> driverRatings;
    private final Map<Long, TeamRatingSnapshot> teamRatings;
    private Map<Long, SeriesStandings> finalStandings;

    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings){
        this.id = id;
        this.year = year;
        if(calendars == null || calendars.isEmpty())
            throw new IllegalArgumentException("Calendars must not be empty");
        Map<Long, List<Long>> calendarCopy = new LinkedHashMap<>();
        for(Map.Entry<Long, List<Long>> calendar : calendars.entrySet()){
            List<Long> tracks = calendar.getValue();
            if(calendar.getKey() == null || tracks == null)
                throw new IllegalArgumentException("Calendars cannot contain null values");
            if(tracks.isEmpty())
                throw new IllegalArgumentException("Series " + calendar.getKey() + " needs at least one race");
            for(Long track : tracks)
                if(track == null)
                    throw new IllegalArgumentException("Calendars cannot contain null values");
            calendarCopy.put(calendar.getKey(), List.copyOf(tracks));
        }
        this.calendars = Collections.unmodifiableMap(calendarCopy);

        if(driverRatings == null || teamRatings == null)
            throw new IllegalArgumentException("Rating snapshots must not be null");
        for(Map.Entry<Long, Double> rating : driverRatings.entrySet()){
            if(rating.getKey() == null || rating.getValue() == null)
                throw new IllegalArgumentException("Rating snapshots cannot contain null values");
            if(rating.getValue() < 0.5 || rating.getValue() > 2.5)
                throw new IllegalArgumentException("Driver ratings must be between 0.5 and 2.5, inclusive");
        }
        for(Map.Entry<Long, TeamRatingSnapshot> rating : teamRatings.entrySet())
            if(rating.getKey() == null || rating.getValue() == null)
                throw new IllegalArgumentException("Rating snapshots cannot contain null values");
        this.driverRatings = Collections.unmodifiableMap(new LinkedHashMap<>(driverRatings));
        this.teamRatings = Collections.unmodifiableMap(new LinkedHashMap<>(teamRatings));
    }

    // Records the final standings; every series on the calendar needs exactly one table
    void close(Map<Long, SeriesStandings> standings){
        if(finalStandings != null)
            throw new IllegalStateException("Season " + year + " is already closed");
        if(standings == null || !standings.keySet().equals(calendars.keySet()))
            throw new IllegalArgumentException("Final standings must cover exactly the series on the calendar");
        for(SeriesStandings table : standings.values())
            if(table == null)
                throw new IllegalArgumentException("Final standings cannot contain null values");
        finalStandings = Collections.unmodifiableMap(new LinkedHashMap<>(standings));
    }

    public boolean isClosed(){
        return finalStandings != null;
    }

    // Number of rounds: the longest calendar
    public int roundCount(){
        int rounds = 0;
        for(List<Long> tracks : calendars.values())
            rounds = Math.max(rounds, tracks.size());
        return rounds;
    }

    public int raceCount(long seriesId){
        return calendarFor(seriesId).size();
    }

    public List<Long> calendarFor(long seriesId){
        List<Long> calendar = calendars.get(seriesId);
        if(calendar == null)
            throw new IllegalArgumentException("Series " + seriesId + " is not on the " + year + " calendar");
        return calendar;
    }

    // Track for a series' round, or empty if the series has no race that round
    public OptionalLong trackFor(long seriesId, int round){
        if(round < 1)
            throw new IllegalArgumentException("Round must be at least 1");
        List<Long> calendar = calendarFor(seriesId);
        return round <= calendar.size() ? OptionalLong.of(calendar.get(round - 1)) : OptionalLong.empty();
    }

    public OptionalDouble startingDriverRating(long driverId){
        Double rating = driverRatings.get(driverId);
        return rating == null ? OptionalDouble.empty() : OptionalDouble.of(rating);
    }

    public Optional<TeamRatingSnapshot> startingTeamRating(long teamId){
        return Optional.ofNullable(teamRatings.get(teamId));
    }

    // Empty until the season closes
    public Optional<SeriesStandings> finalStandings(long seriesId){
        calendarFor(seriesId);
        return finalStandings == null ? Optional.empty() : Optional.of(finalStandings.get(seriesId));
    }

    @Override
    public String toString(){
        return "Season " + year + " (ID: " + id + ", " + calendars.size() + " series, " + roundCount() + " rounds" + (isClosed() ? ", closed" : "") + ")";
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        Season season = (Season) obj;
        return this.id == season.getId();
    }
    @Override
    public int hashCode(){
        return Long.hashCode(id);
    }

    // Accessor methods below
    public long getId(){
        return id;
    }
    public int getYear(){
        return year;
    }
    public Map<Long, List<Long>> getCalendars(){
        return calendars;
    }
    public Map<Long, Double> getDriverRatings(){
        return driverRatings;
    }
    public Map<Long, TeamRatingSnapshot> getTeamRatings(){
        return teamRatings;
    }
}
