package io.rollingstart;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

// One year of racing across every series, run round by round. Each series races in
// its own weeks of the year (at most MAX_WEEKENDS), in order (1.2), and from 1.3 up
// to MAX_RACES_PER_WEEK times in one week. A round is one race day: a week's first
// races run together, then its second races, and so on (see roundsFor). Without
// doubled weeks a race's round is simply its week, as before 1.3; without weeks
// given, a series races in weeks 1, 2, 3... The season ends after the last round.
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
    private final Map<Long, List<Integer>> weekends;   // per series: the round of each race, rising (named for 1.2, when a round was a weekend)
    private final Map<Long, List<Integer>> weeks;      // per series: the week of each race, parallel (the same as the rounds without doubled weeks)
    private final Map<Long, java.util.Set<Integer>> guestRaces;   // per series: weekends whose race is open to guest entries
    private final Map<Long, Double> driverRatings;
    private final Map<Long, TeamRatingSnapshot> teamRatings;
    private final Map<Long, Map<Integer, RaceLength>> raceLengths;   // per series: rounds with their own length
    private final Map<Long, Double> specShares;                       // per spec series: its team share as the season started (1.3)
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

    public static final int MAX_WEEKENDS = 52;
    public static final int MAX_RACES_PER_WEEK = 4;   // per series (Ben)
    public static final int MAX_ROUNDS_PER_WEEK = 2 * MAX_RACES_PER_WEEK;   // 2.1: each race can have a sprint before it
    public static final int MAX_ROUNDS = MAX_WEEKENDS * MAX_ROUNDS_PER_WEEK;

    // The round of each race from each series' weeks (non-decreasing, 1 to MAX_WEEKENDS, at
    // most MAX_RACES_PER_WEEK in one week). A week takes as many rounds as the most races any
    // series runs in it; the k-th race of a series that week runs in the week's k-th round. So
    // round = week + the extra rounds of earlier weeks + (k - 1): without doubled weeks, round = week.
    public static Map<Long, List<Integer>> roundsFor(Map<Long, List<Integer>> weeks){
        return roundsFor(weeks, MAX_RACES_PER_WEEK);
    }

    // 2.1: as above, allowing up to perWeek races of a series in one week (sprints included;
    // World checks the races without them)
    public static Map<Long, List<Integer>> roundsFor(Map<Long, List<Integer>> weeks, int perWeek){
        int[] slots = new int[MAX_WEEKENDS + 2];
        java.util.Arrays.fill(slots, 1);
        for(Map.Entry<Long, List<Integer>> series : weeks.entrySet()){
            List<Integer> list = series.getValue();
            if(list == null)
                throw new IllegalArgumentException("Series " + series.getKey() + "'s weeks must not be null");
            int previous = 0, inWeek = 0;
            for(Integer week : list){
                if(week == null || week < 1 || week > MAX_WEEKENDS)
                    throw new IllegalArgumentException("Weeks run from 1 to " + MAX_WEEKENDS);
                if(week < previous)
                    throw new IllegalArgumentException("Series " + series.getKey() + "'s races must be in week order");
                inWeek = week == previous ? inWeek + 1 : 1;
                if(inWeek > perWeek)
                    throw new IllegalArgumentException("Series " + series.getKey() + " has more than " + MAX_RACES_PER_WEEK + " races in week " + week
                        + (perWeek > MAX_RACES_PER_WEEK ? ", or more sprints than races" : ""));
                slots[week] = Math.max(slots[week], inWeek);
                previous = week;
            }
        }
        int[] first = new int[MAX_WEEKENDS + 2];   // each week's first round
        int extra = 0;
        for(int w = 1; w <= MAX_WEEKENDS; w++){
            first[w] = w + extra;
            extra += slots[w] - 1;
        }
        Map<Long, List<Integer>> rounds = new LinkedHashMap<>();
        for(Map.Entry<Long, List<Integer>> series : weeks.entrySet()){
            List<Integer> list = new java.util.ArrayList<>();
            int previous = 0, inWeek = 0;
            for(int week : series.getValue()){
                inWeek = week == previous ? inWeek + 1 : 1;
                list.add(first[week] + inWeek - 1);
                previous = week;
            }
            rounds.put(series.getKey(), List.copyOf(list));
        }
        return rounds;
    }

    // playoffs: each series with playoffs and its format; its calendar must leave a regular season
    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings,
           Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, PlayoffFormat> playoffs){
        this(id, year, calendars, driverRatings, teamRatings, raceLengths, playoffs, Map.of());
    }

    // weekends: for any series, the weekend of each of its races (rising, 1 to MAX_WEEKENDS);
    // a series left out races on weekends 1, 2, 3...
    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings,
           Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, PlayoffFormat> playoffs, Map<Long, List<Integer>> weekends){
        this(id, year, calendars, driverRatings, teamRatings, raceLengths, playoffs, weekends, Map.of());
    }

    // guestRaces: for any series, the weekends whose race is open to guest entries
    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings,
           Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, PlayoffFormat> playoffs, Map<Long, List<Integer>> weekends,
           Map<Long, java.util.Set<Integer>> guestRaces){
        this(id, year, calendars, driverRatings, teamRatings, raceLengths, playoffs, weekends, guestRaces, Map.of());
    }

    // weekends here are rounds; weeks: for any series, the week of each race (parallel; left out,
    // its weeks are its rounds, as before 1.3)
    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings,
           Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, PlayoffFormat> playoffs, Map<Long, List<Integer>> weekends,
           Map<Long, java.util.Set<Integer>> guestRaces, Map<Long, List<Integer>> weeks){
        this(id, year, calendars, driverRatings, teamRatings, raceLengths, playoffs, weekends, guestRaces, weeks, Map.of());
    }

    // 2.0: the tyres of each series whose races have pit stops this season, set once as it's made
    private Map<Long, TyreSupply> tyres = Map.of();

    void setTyres(Map<Long, TyreSupply> supplies){
        tyres = Collections.unmodifiableMap(new LinkedHashMap<>(supplies));
    }

    // 2.1: races that differ from their series' usual race (series ID to round to format), set
    // once as the season is made. A sprint comes just before a race (not a sprint) of the same
    // series, in the same week and at the same track; a week has at most MAX_RACES_PER_WEEK
    // races besides its sprints; a series with playoffs has its sprints in the regular season.
    private Map<Long, Map<Integer, RaceFormat>> formats = Map.of();

    void setFormats(Map<Long, Map<Integer, RaceFormat>> given){
        if(given == null)
            throw new IllegalArgumentException("Race formats must not be null");
        Map<Long, Map<Integer, RaceFormat>> copy = new LinkedHashMap<>();
        for(Map.Entry<Long, Map<Integer, RaceFormat>> series : given.entrySet()){
            long id = series.getKey();
            if(series.getValue() == null || !calendars.containsKey(id))
                throw new IllegalArgumentException("Series " + id + " has race formats but no calendar");
            List<Integer> rounds = weekends.get(id), seriesWeeks = weeks.get(id);
            List<Long> tracks = calendars.get(id);
            Map<Integer, RaceFormat> kept = new java.util.TreeMap<>();
            for(Map.Entry<Integer, RaceFormat> race : series.getValue().entrySet()){
                if(race.getKey() == null || race.getValue() == null)
                    throw new IllegalArgumentException("Race formats cannot contain null values");
                int i = rounds.indexOf(race.getKey());
                if(i < 0)
                    throw new IllegalArgumentException("Series " + id + " has no race in round " + race.getKey());
                RaceFormat format = race.getValue();
                if(format.sprint()){
                    if(i + 1 >= rounds.size() || !seriesWeeks.get(i + 1).equals(seriesWeeks.get(i)) || !tracks.get(i + 1).equals(tracks.get(i))
                            || given.get(id).getOrDefault(rounds.get(i + 1), RaceFormat.NORMAL).sprint())
                        throw new IllegalArgumentException("A sprint comes just before a race of its series at the same track in the same week");
                    PlayoffFormat playoff = playoffs.get(id);
                    if(playoff != null && i >= rounds.size() - playoff.totalRaces())
                        throw new IllegalArgumentException("Sprints are for the regular season, before the playoffs");
                }
                if(!format.isNormal())
                    kept.put(race.getKey(), format);
            }
            if(!kept.isEmpty())
                copy.put(id, Collections.unmodifiableMap(kept));
        }
        for(Map.Entry<Long, List<Integer>> series : weeks.entrySet()){
            Map<Integer, Integer> perWeek = new java.util.HashMap<>();
            List<Integer> rounds = weekends.get(series.getKey());
            for(int i = 0; i < rounds.size(); i++)
                if(!copy.getOrDefault(series.getKey(), Map.of()).getOrDefault(rounds.get(i), RaceFormat.NORMAL).sprint()
                        && perWeek.merge(series.getValue().get(i), 1, Integer::sum) > MAX_RACES_PER_WEEK)
                    throw new IllegalArgumentException("Series " + series.getKey() + " has more than " + MAX_RACES_PER_WEEK + " races in week " + series.getValue().get(i));
        }
        formats = Collections.unmodifiableMap(copy);
    }

    public RaceFormat formatFor(long seriesId, int round){
        return formats.getOrDefault(seriesId, Map.of()).getOrDefault(round, RaceFormat.NORMAL);
    }
    public boolean isSprint(long seriesId, int round){
        return formatFor(seriesId, round).sprint();
    }
    public Map<Long, Map<Integer, RaceFormat>> getFormats(){
        return formats;
    }
    // Races that aren't sprints
    public int mainRaceCount(long seriesId){
        return raceCount(seriesId) - (int) formats.getOrDefault(seriesId, Map.of()).values().stream().filter(RaceFormat::sprint).count();
    }

    public Optional<TyreSupply> tyresFor(long seriesId){
        return Optional.ofNullable(tyres.get(seriesId));
    }

    // specShares: each spec series and its team share (0 to 1) for this season
    Season(long id, int year, Map<Long, List<Long>> calendars, Map<Long, Double> driverRatings, Map<Long, TeamRatingSnapshot> teamRatings,
           Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, PlayoffFormat> playoffs, Map<Long, List<Integer>> weekends,
           Map<Long, java.util.Set<Integer>> guestRaces, Map<Long, List<Integer>> weeks, Map<Long, Double> specShares){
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

        if(weekends == null)
            throw new IllegalArgumentException("Weekends must not be null");
        Map<Long, List<Integer>> weekendCopy = new LinkedHashMap<>();
        for(Map.Entry<Long, List<Long>> calendar : calendarCopy.entrySet()){
            List<Integer> given = weekends.get(calendar.getKey());
            List<Integer> list = new java.util.ArrayList<>();
            if(given == null)
                for(int i = 1; i <= calendar.getValue().size(); i++)
                    list.add(i);
            else{
                if(given.size() != calendar.getValue().size())
                    throw new IllegalArgumentException("Series " + calendar.getKey() + " needs a weekend for each of its " + calendar.getValue().size() + " races");
                int previous = 0;
                for(Integer weekend : given){
                    if(weekend == null || weekend <= previous)
                        throw new IllegalArgumentException("Series " + calendar.getKey() + "'s races must be in rising rounds, one race a round");
                    if(weekend > MAX_ROUNDS)
                        throw new IllegalArgumentException("A season has at most " + MAX_ROUNDS + " rounds");
                    previous = weekend;
                    list.add(weekend);
                }
            }
            weekendCopy.put(calendar.getKey(), List.copyOf(list));
        }
        for(Long series : weekends.keySet())
            if(!calendarCopy.containsKey(series))
                throw new IllegalArgumentException("Series " + series + " has weekends but no calendar");
        this.weekends = Collections.unmodifiableMap(weekendCopy);

        if(weeks == null)
            throw new IllegalArgumentException("Weeks must not be null");
        Map<Long, List<Integer>> weekCopy = new LinkedHashMap<>();
        for(Map.Entry<Long, List<Integer>> series : weekendCopy.entrySet()){
            List<Integer> given = weeks.get(series.getKey());
            if(given == null){
                if(series.getValue().get(series.getValue().size() - 1) > MAX_WEEKENDS)
                    throw new IllegalArgumentException("Series " + series.getKey() + " races past week " + MAX_WEEKENDS + ", so its weeks are needed");
                weekCopy.put(series.getKey(), series.getValue());
                continue;
            }
            if(given.size() != series.getValue().size())
                throw new IllegalArgumentException("Series " + series.getKey() + " needs a week for each of its races");
            int previous = 0;
            for(Integer week : given){
                if(week == null || week < previous || week < 1 || week > MAX_WEEKENDS)
                    throw new IllegalArgumentException("Series " + series.getKey() + "'s races must be in week order, weeks 1 to " + MAX_WEEKENDS);
                previous = week;
            }
            weekCopy.put(series.getKey(), List.copyOf(given));
        }
        for(Long series : weeks.keySet())
            if(!calendarCopy.containsKey(series))
                throw new IllegalArgumentException("Series " + series + " has weeks but no calendar");
        this.weeks = Collections.unmodifiableMap(weekCopy);

        if(guestRaces == null)
            throw new IllegalArgumentException("Guest races must not be null");
        Map<Long, java.util.Set<Integer>> guestCopy = new LinkedHashMap<>();
        for(Map.Entry<Long, java.util.Set<Integer>> open : guestRaces.entrySet()){
            if(open.getKey() == null || open.getValue() == null || !weekendCopy.containsKey(open.getKey()))
                throw new IllegalArgumentException("Series " + open.getKey() + " has guest races but no calendar");
            for(Integer weekend : open.getValue())
                if(weekend == null || !weekendCopy.get(open.getKey()).contains(weekend))
                    throw new IllegalArgumentException("Series " + open.getKey() + " has no race in round " + weekend + " to open to guests");
            if(!open.getValue().isEmpty())
                guestCopy.put(open.getKey(), java.util.Set.copyOf(new java.util.TreeSet<>(open.getValue())));
        }
        this.guestRaces = Collections.unmodifiableMap(guestCopy);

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
                if(round.getKey() == null || !weekendCopy.get(series.getKey()).contains(round.getKey()))
                    throw new IllegalArgumentException("Series " + series.getKey() + " has no race in round " + round.getKey());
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

        if(specShares == null)
            throw new IllegalArgumentException("Spec shares must not be null");
        Map<Long, Double> specCopy = new LinkedHashMap<>();
        for(Map.Entry<Long, Double> spec : specShares.entrySet()){
            if(spec.getKey() == null || spec.getValue() == null)
                throw new IllegalArgumentException("Spec shares cannot contain null values");
            if(!calendarCopy.containsKey(spec.getKey()))
                throw new IllegalArgumentException("Series " + spec.getKey() + " is spec but has no calendar");
            if(!(spec.getValue() >= 0 && spec.getValue() <= 1))
                throw new IllegalArgumentException("A spec series' team share must be from 0% to 100%");
            specCopy.put(spec.getKey(), spec.getValue());
        }
        this.specShares = Collections.unmodifiableMap(specCopy);
    }

    // The series' team share for this season, if it was a spec series
    public Optional<Double> specShareFor(long seriesId){
        return Optional.ofNullable(specShares.get(seriesId));
    }

    public Map<Long, Double> getSpecShares(){
        return specShares;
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

    // Number of rounds: the last weekend any series races
    public int roundCount(){
        int rounds = 0;
        for(List<Integer> list : weekends.values())
            rounds = Math.max(rounds, list.get(list.size() - 1));
        return rounds;
    }

    // True if the series' race that weekend is open to guest entries
    public boolean openToGuests(long seriesId, int round){
        return guestRaces.getOrDefault(seriesId, java.util.Set.of()).contains(round);
    }

    public Map<Long, java.util.Set<Integer>> getGuestRaces(){
        return guestRaces;
    }

    // The weekend of each of the series' races, in order
    public List<Integer> weekendsFor(long seriesId){
        calendarFor(seriesId);
        return weekends.get(seriesId);
    }

    public Map<Long, List<Integer>> getWeekends(){
        return weekends;
    }

    // The week of each of the series' races, in order (the same as its rounds without doubled weeks)
    public List<Integer> weeksFor(long seriesId){
        calendarFor(seriesId);
        return weeks.get(seriesId);
    }

    public Map<Long, List<Integer>> getWeeks(){
        return weeks;
    }

    // True if some series races more than once in a week this season
    public boolean hasDoubledWeeks(){
        return !weeks.equals(weekends);
    }

    // The week a round falls in
    public int weekOf(int round){
        for(Map.Entry<Long, List<Integer>> series : weekends.entrySet()){
            int index = series.getValue().indexOf(round);
            if(index >= 0)
                return weeks.get(series.getKey()).get(index);
        }
        if(!hasDoubledWeeks())
            return round;
        int[] slots = new int[MAX_WEEKENDS + 1];   // a round nobody races in: find its week from each week's rounds
        java.util.Arrays.fill(slots, 1);
        for(List<Integer> list : weeks.values()){
            int previous = 0, inWeek = 0;
            for(int week : list){
                inWeek = week == previous ? inWeek + 1 : 1;
                slots[week] = Math.max(slots[week], inWeek);
                previous = week;
            }
        }
        int start = 1;
        for(int w = 1; w <= MAX_WEEKENDS; w++){
            if(round < start + slots[w])
                return w;
            start += slots[w];
        }
        return MAX_WEEKENDS;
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
        int race = weekends.get(seriesId).indexOf(round);
        return race >= 0 ? OptionalLong.of(calendar.get(race)) : OptionalLong.empty();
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
