package io.rollingstart.server;

import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.World;
import io.rollingstart.engine.HallOfFame;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Teammate head-to-heads and rivalries, from stored results.
//
// Head-to-head: every race two drivers started for the same team. Qualifying goes to
// the better grid slot (a driver with no grid slot loses); the race goes to whoever
// is listed ahead in the result.
// Rivalry score: a close fight in a race (both classified in the top five and next
// to each other) earns 1, finishing first and second in a championship earns 5; each
// times the series' weight (as for the Hall of Fame), so top-tier fights count most.
final class RivalryViews {
    private RivalryViews(){}

    static final double RIVALRY_FLOOR = 6;
    private static final int CLOSE_TOP = 5;
    private static final double TITLE_FIGHT = 5;

    private static final class HeadToHead {
        long teammate, team;
        int races, qualifyingAhead, qualifyingBehind, raceAhead, raceBehind, points, teammatePoints;
        int firstYear = Integer.MAX_VALUE, lastYear;
    }

    static List<Map<String, Object>> headToHeads(World world, long driverId){
        Map<String, HeadToHead> pairs = new LinkedHashMap<>();
        List<RaceResult> results = new ArrayList<>(world.raceResults());
        results.sort(Comparator.comparingLong(RaceResult::getId));
        for(RaceResult result : results){
            List<RaceEntry> entries = result.getEntries();
            int mine = -1;
            for(int i = 0; i < entries.size(); i++)
                if(entries.get(i).driverId() == driverId)
                    mine = i;
            if(mine < 0)
                continue;
            RaceEntry me = entries.get(mine);
            for(int i = 0; i < entries.size(); i++){
                RaceEntry other = entries.get(i);
                if(i == mine || other.teamId() != me.teamId() || other.sameCar(me))
                    continue;   // crewmates in a shared car aren't measured against each other
                HeadToHead h = pairs.computeIfAbsent(other.driverId() + ":" + me.teamId(), k -> new HeadToHead());
                h.teammate = other.driverId();
                h.team = me.teamId();
                h.races++;
                h.firstYear = Math.min(h.firstYear, result.getSeason());
                h.lastYear = Math.max(h.lastYear, result.getSeason());
                int myGrid = me.gridPosition().orElse(Integer.MAX_VALUE), theirGrid = other.gridPosition().orElse(Integer.MAX_VALUE);
                if(myGrid < theirGrid) h.qualifyingAhead++;
                else if(theirGrid < myGrid) h.qualifyingBehind++;
                if(mine < i) h.raceAhead++; else h.raceBehind++;
                h.points += me.points();
                h.teammatePoints += other.points();
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for(HeadToHead h : pairs.values()){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("teammate", BrowseViews.driverLink(world, h.teammate));
            row.put("team", BrowseViews.teamLink(world, h.team, h.lastYear));
            row.put("years", h.firstYear == h.lastYear ? String.valueOf(h.firstYear) : h.firstYear + "–" + h.lastYear);
            row.put("races", h.races);
            row.put("qualifying", h.qualifyingAhead + "–" + h.qualifyingBehind);
            row.put("race", h.raceAhead + "–" + h.raceBehind);
            row.put("points", h.points + "–" + h.teammatePoints);
            row.put("won", h.raceAhead > h.raceBehind);
            rows.add(row);
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> (String) r.get("years")).reversed());
        return rows;
    }

    private record Pair(long a, long b){
        static Pair of(long x, long y){
            return x < y ? new Pair(x, y) : new Pair(y, x);
        }
    }

    private static final class Rivalry {
        double score;
        int closeFights;
        List<String> titleFights = new ArrayList<>();
        boolean teammates;
    }

    private static Map<Pair, Rivalry> all(World world){
        Map<Pair, Rivalry> rivalries = new HashMap<>();
        for(RaceResult result : world.raceResults()){
            double weight = HallOfFame.weight(world, result.getSeriesId());
            List<RaceEntry> cars = result.carLeads();   // neighbouring cars; every crew member of each
            for(int i = 0; i + 1 < cars.size() && i + 1 < CLOSE_TOP; i++){
                RaceEntry xCar = cars.get(i), yCar = cars.get(i + 1);
                if(!xCar.status().isClassified() || !yCar.status().isClassified())
                    continue;
                for(RaceEntry x : result.crewOf(xCar))
                    for(RaceEntry y : result.crewOf(yCar)){
                Rivalry r = rivalries.computeIfAbsent(Pair.of(x.driverId(), y.driverId()), k -> new Rivalry());
                r.score += weight;
                r.closeFights++;
                if(x.teamId() == y.teamId())
                    r.teammates = true;
                    }
            }
        }
        for(Season season : world.seasons())
            if(season.isClosed())
                for(Series series : world.allSeries()){
                    var table = season.finalStandings(series.getId());
                    if(table.isEmpty() || table.get().drivers().size() < 2)
                        continue;
                    SeriesStandings s = table.get();
                    Rivalry r = rivalries.computeIfAbsent(Pair.of(s.drivers().get(0).id(), s.drivers().get(1).id()), k -> new Rivalry());
                    r.score += TITLE_FIGHT * HallOfFame.weight(world, series.getId());
                    r.titleFights.add(series.getName(season.getYear()) + " " + season.getYear());
                }
        return rivalries;
    }

    private static Map<String, Object> row(World world, Pair pair, Rivalry r, long perspective){
        Map<String, Object> row = new LinkedHashMap<>();
        if(perspective < 0){
            row.put("driver", BrowseViews.driverLink(world, pair.a()));
            row.put("rival", BrowseViews.driverLink(world, pair.b()));
        }
        else
            row.put("rival", BrowseViews.driverLink(world, pair.a() == perspective ? pair.b() : pair.a()));
        row.put("score", Math.round(r.score * 10.0) / 10.0);
        row.put("closeFights", r.closeFights);
        row.put("titleFights", r.titleFights);
        row.put("teammates", r.teammates);
        return row;
    }

    // A driver's biggest rivals (up to three, above the floor)
    static List<Map<String, Object>> rivalsOf(World world, long driverId){
        return all(world).entrySet().stream().filter(e -> (e.getKey().a() == driverId || e.getKey().b() == driverId) && e.getValue().score >= RIVALRY_FLOOR)
            .sorted(Comparator.comparingDouble((Map.Entry<Pair, Rivalry> e) -> -e.getValue().score))
            .limit(3).map(e -> row(world, e.getKey(), e.getValue(), driverId)).toList();
    }

    // The ten greatest rivalries
    static List<Map<String, Object>> greatest(World world){
        return all(world).entrySet().stream().filter(e -> e.getValue().score >= RIVALRY_FLOOR)
            .sorted(Comparator.comparingDouble((Map.Entry<Pair, Rivalry> e) -> -e.getValue().score).thenComparingLong(e -> e.getKey().a()))
            .limit(10).map(e -> row(world, e.getKey(), e.getValue(), -1)).toList();
    }

    // ---------------------------------------------------------------- charts

    // Points after each race for the top five in a series' season (final table if
    // closed, live table otherwise). Drivers are listed by ID so a colour sticks to a driver.
    static Map<String, Object> pointsProgression(World world, long seriesId, int year){
        List<RaceResult> results = world.resultsFor(year, seriesId);
        Map<Long, Integer> totals = new HashMap<>();
        for(RaceResult r : results)
            for(RaceEntry e : r.getEntries())
                totals.merge(e.driverId(), e.points(), Integer::sum);
        List<Long> top = totals.entrySet().stream()
            .sorted(Map.Entry.<Long, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .limit(5).map(Map.Entry::getKey).sorted().toList();
        List<Map<String, Object>> lines = new ArrayList<>();
        for(long driverId : top){
            List<Integer> points = new ArrayList<>();
            int running = 0;
            for(RaceResult r : results){
                running += r.entryFor(driverId).map(RaceEntry::points).orElse(0);
                points.add(running);
            }
            Map<String, Object> line = new LinkedHashMap<>(BrowseViews.driverLink(world, driverId));
            line.put("points", points);
            lines.add(line);
        }
        List<String> races = results.stream().map(r -> "R" + r.getRound() + " " + world.track(r.getTrackId()).getName()).toList();
        return Map.of("races", races, "lines", lines);
    }
}
