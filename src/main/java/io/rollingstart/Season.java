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
    private final Map<Long, Map<Integer, RaceLength>> raceLengths;   // per series: rounds with their own length
    private final Map<Long, PlayoffFormat> playoffs;                  // per series with playoffs: the format as the season started
    private Map<Long, SeriesStandings> finalStandings;

    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings){
        this(id, year, calendars, driverRatings, teamRatings, Map.of());
    }

    // raceLengths: for any series, the rounds that don't use the series' own length
    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings,
           Map<Long, Map<Integer, RaceLength>> raceLengths){
        this(id, year, calendars, driverRatings, teamRatings, raceLengths, Map.of());
    }

    // playoffs: each series with playoffs and its format; its calendar must leave a regular season
    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings,
           Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, PlayoffFormat> playoffs){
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

        if(raceLengths == null)
            throw new IllegalArgumentException("Race lengths must not be null");
        Map<Long, Map<Integer, RaceLength>> lengthCopy = new LinkedHashMap<>();
        for(Map.Entry<Long, Map<Integer, RaceLength>> series : raceLengths.entrySet()){
            if(series.getKey() == null || series.getValue() == null)
                throw new IllegalArgumentException("Race lengths cannot contain null values");
            List<Long> calendar = calendarCopy.get(series.getKey());
            if(calendar == null)
                throw new IllegalArgumentException("Series " + series.getKey() + " has race lengths but no calendar");
            Map<Integer, RaceLength> rounds = new java.util.TreeMap<>();
            for(Map.Entry<Integer, RaceLength> round : series.getValue().entrySet()){
                if(round.getKey() == null || round.getValue() == null)
                    throw new IllegalArgumentException("Race lengths cannot contain null values");
                if(round.getKey() < 1 || round.getKey() > calendar.size())
                    throw new IllegalArgumentException("Series " + series.getKey() + " has no round " + round.getKey());
                rounds.put(round.getKey(), round.getValue());
            }
            if(!rounds.isEmpty())
                lengthCopy.put(series.getKey(), Collections.unmodifiableMap(rounds));
        }
        this.raceLengths = Collections.unmodifiableMap(lengthCopy);

        if(playoffs == null)
            throw new IllegalArgumentException("Playoffs must not be null");
        Map<Long, PlayoffFormat> playoffCopy = new LinkedHashMap<>();
        for(Map.Entry<Long, PlayoffFormat> p : playoffs.entrySet()){
            if(p.getKey() == null || p.getValue() == null)
                throw new IllegalArgumentException("Playoffs cannot contain null values");
            List<Long> calendar = calendarCopy.get(p.getKey());
            if(calendar == null)
                throw new IllegalArgumentException("Series " + p.getKey() + " has playoffs but no calendar");
            if(calendar.size() <= p.getValue().totalRaces())
                throw new IllegalArgumentException("Series " + p.getKey() + "'s playoffs take " + p.getValue().totalRaces()
                    + " races, so its calendar needs at least " + (p.getValue().totalRaces() + 1) + " to leave a regular season");
            playoffCopy.put(p.getKey(), p.getValue());
        }
        this.playoffs = Collections.unmodifiableMap(playoffCopy);
    }

    // The series' playoff format for this season, if it has playoffs
    public Optional<PlayoffFormat> playoffsFor(long seriesId){
        return Optional.ofNullable(playoffs.get(seriesId));   // empty too for a series not on this calendar
    }

    public Map<Long, PlayoffFormat> getPlayoffs(){
        return playoffs;
    }

    // A round's own race length, if it doesn't use the series' length
    public Optional<RaceLength> raceLengthFor(long seriesId, int round){
        calendarFor(seriesId);
        return Optional.ofNullable(raceLengths.getOrDefault(seriesId, Map.of()).get(round));
    }

    public Map<Long, Map<Integer, RaceLength>> getRaceLengths(){
        return raceLengths;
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

    // Empty until the season closes, and for a series that wasn't on this season's calendar
    // (one added later): pages ask every season about every series
    public Optional<SeriesStandings> finalStandings(long seriesId){
        return finalStandings == null ? Optional.empty() : Optional.ofNullable(finalStandings.get(seriesId));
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
