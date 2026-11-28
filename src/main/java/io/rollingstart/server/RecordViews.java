package io.rollingstart.server;

import io.rollingstart.Driver;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// The record book, worked out from stored results and final tables: all-time, or
// for one series. Leaderboards show the top ten (ties share a place); single
// records (youngest winner, longest streak...) show the holder and the race.
final class RecordViews {
    private RecordViews(){}

    private static final int TOP = 10;

    private static final class Tally {
        int titles, wins, podiums, poles, fastestLaps, starts, points, stageWins;
    }

    // seriesId null = every series
    static Map<String, Object> records(World world, Long seriesId){
        Map<Long, Tally> drivers = new HashMap<>();
        Map<Long, Tally> teams = new HashMap<>();
        Map<String, Object> view = new LinkedHashMap<>();

        RaceEntry youngest = null, oldest = null;
        RaceResult youngestRace = null, oldestRace = null;
        // Win streaks run through each series' races in order
        Map<Long, long[]> streaks = new HashMap<>();   // series -> {driver, length}
        long streakDriver = -1, streakSeries = -1;
        int bestStreak = 0;
        RaceResult streakEnd = null;
        Map<String, Integer> seasonWins = new HashMap<>();   // "year:series:driver" -> wins

        List<RaceResult> results = new ArrayList<>(world.raceResults());
        results.sort(Comparator.comparingInt(RaceResult::getSeason).thenComparingInt(RaceResult::getRound).thenComparingLong(RaceResult::getSeriesId));
        for(RaceResult result : results){
            if(seriesId != null && result.getSeriesId() != seriesId)
                continue;
            for(RaceEntry e : result.getEntries()){
                boolean started = e.status() != io.rollingstart.FinishStatus.DNQ && e.status() != io.rollingstart.FinishStatus.DNS;
                boolean classified = e.status().isClassified();
                int position = e.position().orElse(0);
                Tally d = drivers.computeIfAbsent(e.driverId(), k -> new Tally());
                Tally t = teams.computeIfAbsent(e.teamId(), k -> new Tally());
                if(started){ d.starts++; t.starts++; }
                if(classified && position == 1){ d.wins++; t.wins++; }
                if(classified && position >= 1 && position <= 3){ d.podiums++; t.podiums++; }
                if(e.pole()){ d.poles++; t.poles++; }
                if(e.fastestLap()){ d.fastestLaps++; t.fastestLaps++; }
                d.stageWins += e.stageWins();
                t.stageWins += e.stageWins();
                d.points += e.points();
                t.points += e.points();
            }
            result.winner().filter(w -> w.status().isClassified()).ifPresent(w -> {
                String key = result.getSeason() + ":" + result.getSeriesId() + ":" + w.driverId();
                seasonWins.merge(key, 1, Integer::sum);
            });
            var winner = result.winner().filter(w -> w.status().isClassified());
            if(winner.isPresent()){
                RaceEntry w = winner.get();
                int age = world.driver(w.driverId()).ageAtThisTime(result.getSeason());
                if(youngest == null || age < world.driver(youngest.driverId()).ageAtThisTime(youngestRace.getSeason())){
                    youngest = w;
                    youngestRace = result;
                }
                if(oldest == null || age > world.driver(oldest.driverId()).ageAtThisTime(oldestRace.getSeason())){
                    oldest = w;
                    oldestRace = result;
                }
                long[] streak = streaks.computeIfAbsent(result.getSeriesId(), k -> new long[]{-1, 0});
                if(streak[0] == w.driverId())
                    streak[1]++;
                else{
                    streak[0] = w.driverId();
                    streak[1] = 1;
                }
                if(streak[1] > bestStreak){
                    bestStreak = (int) streak[1];
                    streakDriver = w.driverId();
                    streakSeries = result.getSeriesId();
                    streakEnd = result;
                }
            }
            else
                streaks.remove(result.getSeriesId());
        }

        for(Season season : world.seasons()){
            if(!season.isClosed())
                continue;
            for(Series series : world.allSeries()){
                if(seriesId != null && series.getId() != seriesId)
                    continue;
                var table = season.finalStandings(series.getId());
                if(table.isEmpty())
                    continue;
                SeriesStandings standings = table.get();
                standings.driverChampions().forEach(champion -> drivers.computeIfAbsent(champion, k -> new Tally()).titles++);
                teams.computeIfAbsent(standings.teamChampion(), k -> new Tally()).titles++;
            }
        }

        List<Map<String, Object>> driverBoards = new ArrayList<>();
        driverBoards.add(board(world, drivers, "Titles", t -> t.titles, true));
        driverBoards.add(board(world, drivers, "Wins", t -> t.wins, true));
        driverBoards.add(board(world, drivers, "Podiums", t -> t.podiums, true));
        driverBoards.add(board(world, drivers, "Poles", t -> t.poles, true));
        driverBoards.add(board(world, drivers, "Fastest laps", t -> t.fastestLaps, true));
        if(drivers.values().stream().anyMatch(t -> t.stageWins > 0))
            driverBoards.add(board(world, drivers, "Stage wins", t -> t.stageWins, true));
        driverBoards.add(board(world, drivers, "Starts", t -> t.starts, true));
        driverBoards.add(board(world, drivers, "Points", t -> t.points, true));
        view.put("drivers", driverBoards);
        List<Map<String, Object>> teamBoards = new ArrayList<>();
        teamBoards.add(board(world, teams, "Titles", t -> t.titles, false));
        teamBoards.add(board(world, teams, "Wins", t -> t.wins, false));
        teamBoards.add(board(world, teams, "Poles", t -> t.poles, false));
        view.put("teams", teamBoards);

        List<Map<String, Object>> singles = new ArrayList<>();
        if(youngest != null){
            singles.add(single(world, "Youngest winner", youngest.driverId(), world.driver(youngest.driverId()).ageAtThisTime(youngestRace.getSeason()) + " years old", youngestRace));
            singles.add(single(world, "Oldest winner", oldest.driverId(), world.driver(oldest.driverId()).ageAtThisTime(oldestRace.getSeason()) + " years old", oldestRace));
        }
        if(bestStreak > 1)
            singles.add(single(world, "Longest winning streak", streakDriver, bestStreak + " in a row in the " + world.series(streakSeries).getName(streakEnd.getSeason()), streakEnd));
        String mostKey = null;
        for(Map.Entry<String, Integer> e : seasonWins.entrySet())
            if(mostKey == null || e.getValue() > seasonWins.get(mostKey) || (e.getValue().equals(seasonWins.get(mostKey)) && e.getKey().compareTo(mostKey) < 0))
                mostKey = e.getKey();
        if(mostKey != null){
            String[] parts = mostKey.split(":");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", "Most wins in a season");
            row.put("driver", BrowseViews.driverLink(world, Long.parseLong(parts[2])));
            row.put("detail", seasonWins.get(mostKey) + " wins, " + world.series(Long.parseLong(parts[1])).getName(Integer.parseInt(parts[0])) + " " + parts[0]);
            singles.add(row);
        }
        view.put("singles", singles);
        if(seriesId == null)
            view.put("rivalries", RivalryViews.greatest(world));
        return view;
    }

    private interface Stat { int of(Tally t); }

    private static Map<String, Object> board(World world, Map<Long, Tally> tallies, String label, Stat stat, boolean drivers){
        List<Map.Entry<Long, Tally>> sorted = tallies.entrySet().stream().filter(e -> stat.of(e.getValue()) > 0)
            .sorted(Comparator.comparingInt((Map.Entry<Long, Tally> e) -> -stat.of(e.getValue())).thenComparingLong(Map.Entry::getKey)).toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        int place = 0, previous = -1;
        for(int i = 0; i < sorted.size(); i++){
            int value = stat.of(sorted.get(i).getValue());
            if(value != previous)
                place = i + 1;
            if(place > TOP)
                break;
            previous = value;
            Map<String, Object> row = new LinkedHashMap<>(drivers ? BrowseViews.driverLink(world, sorted.get(i).getKey()) : BrowseViews.teamLink(world, sorted.get(i).getKey()));
            row.put("place", place);
            row.put("value", value);
            if(drivers)
                row.put("active", world.driver(sorted.get(i).getKey()).getStatus() != io.rollingstart.DriverStatus.RETIRED);
            rows.add(row);
        }
        return Map.of("label", label, "rows", rows);
    }

    private static Map<String, Object> single(World world, String label, long driverId, String detail, RaceResult race){
        Driver driver = world.driver(driverId);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("driver", BrowseViews.driverLink(world, driver.getId()));
        row.put("detail", detail + " · " + world.series(race.getSeriesId()).getName(race.getSeason()) + " " + race.getSeason() + ", round " + race.getRound() + " at " + world.track(race.getTrackId()).getName());
        return row;
    }
}
