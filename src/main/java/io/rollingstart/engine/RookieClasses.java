package io.rollingstart.engine;

import io.rollingstart.CareerStats;
import io.rollingstart.Driver;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.SeriesStandings;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

// 1.4: rookie classes (the drivers who arrived for one season), scored by the Hall of Fame
// points of their best five, so a big class isn't ahead just for being big. Points come late in
// a career, so a class is also ranked against the older ones at the same number of seasons.
// The starting field isn't a rookie class: it's shown, but not scored or ranked.
public final class RookieClasses {
    public static final int COUNTED = 5;
    private static final int MIN_COMPARED = 3;   // a "same age" rank needs this many classes, itself included

    private final TreeMap<Integer, List<Driver>> classes = new TreeMap<>();
    private final Map<Long, NavigableMap<Integer, Double>> points;
    private final Map<Long, CareerStats> stats = new HashMap<>();
    private final Set<Long> topTier = new HashSet<>();
    private final int firstYear;
    private final int lastClosed;   // 0 before any season has closed
    private final Map<Integer, Double> scores = new HashMap<>();   // ranked classes, to date

    public RookieClasses(World world){
        firstYear = world.getFirstYear();
        for(Driver d : world.drivers())
            classes.computeIfAbsent(d.getDebutSeason(), k -> new ArrayList<>()).add(d);
        points = HallOfFame.pointsBySeason(world);
        for(RaceResult r : world.raceResults()){
            boolean top = world.series(r.getSeriesId()).isTopTier();
            for(RaceEntry e : r.getEntries()){
                stats.merge(e.driverId(), CareerStats.NONE.plus(e, r.isSprint()), CareerStats::plus);
                if(top)
                    topTier.add(e.driverId());
            }
        }
        int last = 0;
        for(Season season : world.seasons())
            if(season.isClosed()){
                last = Math.max(last, season.getYear());
                for(long seriesId : season.getCalendars().keySet())
                    for(long champion : season.finalStandings(seriesId).map(SeriesStandings::driverChampions).orElse(List.of()))
                        stats.merge(champion, CareerStats.NONE.plusChampionship(), CareerStats::plus);
            }
        lastClosed = last;
        for(int year : classes.keySet())
            if(year != firstYear)
                scores.put(year, score(year, Integer.MAX_VALUE));
    }

    public CareerStats stats(long driverId){
        return stats.getOrDefault(driverId, CareerStats.NONE);
    }

    public double pointsOf(long driverId, int throughYear){
        NavigableMap<Integer, Double> seasons = points.get(driverId);
        return seasons == null ? 0 : seasons.headMap(throughYear, true).values().stream().mapToDouble(p -> p).sum();
    }

    // The best five careers' points through a season
    public double score(int year, int throughYear){
        return tenths(classes.get(year).stream().map(d -> pointsOf(d.getId(), throughYear)).sorted(Comparator.reverseOrder()).limit(COUNTED).mapToDouble(p -> p).sum());
    }

    public Integer rank(int year){
        Double score = scores.get(year);
        return score == null || score == 0 ? null : 1 + (int) scores.values().stream().filter(s -> s > score).count();
    }

    public record SameAge(int rank, int of, int seasons){}

    // Against every class that has raced as many finished seasons, at that point of their careers
    public SameAge sameAge(int year){
        int seasons = lastClosed - year + 1;
        if(year == firstYear || seasons < 1)
            return null;
        double own = score(year, lastClosed);
        int rank = 1, of = 1;
        for(int other : scores.keySet())
            if(other < year){
                of++;
                if(score(other, other + seasons - 1) > own)
                    rank++;
            }
        return own == 0 || of < MIN_COMPARED ? null : new SameAge(rank, of, seasons);
    }

    public List<Driver> best(int year){
        return classes.get(year).stream().sorted(Comparator.comparingDouble((Driver d) -> -pointsOf(d.getId(), Integer.MAX_VALUE))
            .thenComparing(d -> -stats(d.getId()).starts()).thenComparing(Driver::getId)).toList();
    }

    public List<Integer> years(){
        return List.copyOf(classes.keySet());
    }

    // The drivers the career began with: not a rookie class
    public boolean isStartingField(int year){
        return year == firstYear;
    }

    // The score to date, or null for the starting field
    public Double score(int year){
        return scores.get(year);
    }

    public int ranked(){
        return (int) scores.values().stream().filter(s -> s > 0).count();
    }

    public boolean racedTopTier(long driverId){
        return topTier.contains(driverId);
    }

    public static double tenths(double value){
        return Math.round(value * 10.0) / 10.0;
    }
}
