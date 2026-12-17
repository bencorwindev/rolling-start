package io.rollingstart.engine;

import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 1.4: dynasties (Ben's bar): a driver or team with three titles in a row in a series, or a team
// with ten race wins in a row in one (across seasons). Worked out from results and final tables.
public final class Dynasties {
    public static final int TITLES = 3;
    public static final int WINS = 10;

    private Dynasties(){}

    // Titles in consecutive seasons. endedIn is the season somebody else won, 0 while it lasts
    // or if the series stopped running.
    public record TitleRun(long seriesId, boolean team, long holder, int from, int to, int endedIn, boolean current){
        public int length(){
            return to - from + 1;
        }
    }

    // A team's wins in a row; endedBy is the race they lost, null while it lasts
    public record WinRun(long seriesId, long team, List<RaceResult> wins, RaceResult endedBy, boolean current){
        public int length(){
            return wins.size();
        }
    }

    public static List<TitleRun> titleRuns(World world, Series series){
        List<TitleRun> runs = new ArrayList<>();
        for(boolean team : new boolean[]{false, true}){
            Map<Long, Integer> running = new LinkedHashMap<>();   // holder -> first season of the run
            int previous = 0;
            for(Season season : closed(world)){
                Optional<SeriesStandings> table = season.finalStandings(series.getId());
                if(table.isEmpty())
                    continue;
                int year = season.getYear();
                Set<Long> champions = new HashSet<>(team ? List.of(table.get().teamChampion()) : table.get().driverChampions());
                Map<Long, Integer> next = new LinkedHashMap<>();
                for(Map.Entry<Long, Integer> run : running.entrySet())
                    if(previous == year - 1 && champions.contains(run.getKey()))
                        next.put(run.getKey(), run.getValue());
                    else
                        keep(runs, new TitleRun(series.getId(), team, run.getKey(), run.getValue(), previous, previous == year - 1 ? year : 0, false));
                for(long champion : champions)
                    next.putIfAbsent(champion, year);
                running = next;
                previous = year;
            }
            boolean current = !closed(world).isEmpty() && previous == closed(world).get(closed(world).size() - 1).getYear();
            for(Map.Entry<Long, Integer> run : running.entrySet())
                keep(runs, new TitleRun(series.getId(), team, run.getKey(), run.getValue(), previous, 0, current));
        }
        return runs;
    }

    private static void keep(List<TitleRun> runs, TitleRun run){
        if(run.length() >= TITLES)
            runs.add(run);
    }

    public static List<WinRun> winRuns(World world, Series series){
        List<WinRun> runs = new ArrayList<>();
        List<RaceResult> wins = new ArrayList<>();
        long holder = -1;
        int latest = 0;
        for(Season season : world.seasons().stream().sorted(Comparator.comparingInt(Season::getYear)).toList()){
            latest = season.getYear();
            for(RaceResult r : world.resultsFor(season.getYear(), series.getId())){
                if(r.isSprint())
                    continue;   // 2.1: runs of race wins
                long winner = r.winner().filter(w -> w.status().isClassified()).map(RaceEntry::teamId).orElse(-1L);
                if(winner != holder){
                    if(wins.size() >= WINS)
                        runs.add(new WinRun(series.getId(), holder, wins, r, false));
                    wins = new ArrayList<>();
                    holder = winner;
                }
                if(winner != -1)
                    wins.add(r);
            }
        }
        if(wins.size() >= WINS)   // over if the series or the team has stopped
            runs.add(new WinRun(series.getId(), holder, wins, null, wins.get(wins.size() - 1).getSeason() >= latest - 1 && world.team(holder).getStatus() != TeamStatus.FOLDED));
        return runs;
    }

    private static List<Season> closed(World world){
        return world.seasons().stream().filter(Season::isClosed).sorted(Comparator.comparingInt(Season::getYear)).toList();
    }
}
