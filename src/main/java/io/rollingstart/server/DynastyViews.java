package io.rollingstart.server;

import io.rollingstart.Series;
import io.rollingstart.World;
import io.rollingstart.engine.Dynasties;
import io.rollingstart.engine.Dynasties.TitleRun;
import io.rollingstart.engine.Dynasties.WinRun;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 1.4: the Dynasties panel on the History page
final class DynastyViews {
    private DynastyViews(){}

    // Every dynasty: current ones first, then the latest
    static List<Map<String, Object>> dynasties(World world){
        record Row(boolean current, int to, int length, Map<String, Object> view){}
        List<Row> rows = new ArrayList<>();
        for(Series series : world.allSeries()){
            for(TitleRun run : Dynasties.titleRuns(world, series)){
                Map<String, Object> view = row(world, series, run.team() ? null : run.holder(), run.team() ? run.holder() : null, run.from(), run.to(), run.current());
                view.put("what", run.length() + (run.team() ? " teams' titles in a row" : " titles in a row"));
                rows.add(new Row(run.current(), run.to(), run.length(), view));
            }
            for(WinRun run : Dynasties.winRuns(world, series)){
                int from = run.wins().get(0).getSeason(), to = run.wins().get(run.length() - 1).getSeason();
                Map<String, Object> view = row(world, series, null, run.team(), from, to, run.current());
                view.put("what", run.length() + " race wins in a row");
                rows.add(new Row(run.current(), to, run.length(), view));
            }
        }
        rows.sort(Comparator.comparing((Row r) -> !r.current()).thenComparing(r -> -r.to()).thenComparing(r -> -r.length()));
        return rows.stream().map(Row::view).toList();
    }

    private static Map<String, Object> row(World world, Series series, Long driver, Long team, int from, int to, boolean current){
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("driver", driver == null ? null : BrowseViews.driverLink(world, driver));
        view.put("team", team == null ? null : BrowseViews.teamLink(world, team, to));
        view.put("series", series.getName(to));
        view.put("from", from);
        view.put("to", to);
        view.put("current", current);
        return view;
    }
}
