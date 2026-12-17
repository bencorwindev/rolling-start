package io.rollingstart.server;

import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Track;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// 1.4: the track list and each track's page, worked out from stored results. A page covers the
// whole track; wins are counted for all its layouts together and for each one.
final class TrackViews {
    private static final int TOP = 10;

    private TrackViews(){}

    // Wins and races at a track, or at one layout of it
    private static final class Tally {
        final Set<String> races = new HashSet<>();   // classes racing together are one race
        final Map<Long, Integer> drivers = new HashMap<>();
        final Map<Long, Integer> teams = new HashMap<>();
        int first = Integer.MAX_VALUE, last = 0;

        void add(World world, RaceResult r){
            races.add(r.getSeason() + ":" + r.getRound() + ":" + world.hostOf(r.getSeriesId()).getId());
            first = Math.min(first, r.getSeason());
            last = Math.max(last, r.getSeason());
            r.winner().filter(w -> w.status().isClassified()).ifPresent(w -> {
                for(RaceEntry member : r.crewOf(w))
                    drivers.merge(member.driverId(), 1, Integer::sum);
                teams.merge(w.teamId(), 1, Integer::sum);
            });
        }

        void into(World world, Map<String, Object> view){
            view.put("races", races.size());
            view.put("first", races.isEmpty() ? null : first);
            view.put("last", races.isEmpty() ? null : last);
            view.put("drivers", board(drivers).stream().map(e -> row(BrowseViews.driverLink(world, e.getKey()), e.getValue())).toList());
            view.put("teams", board(teams).stream().map(e -> row(BrowseViews.teamLink(world, e.getKey()), e.getValue())).toList());
        }

        private static List<Map.Entry<Long, Integer>> board(Map<Long, Integer> wins){
            return wins.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<Long, Integer> e) -> -e.getValue()).thenComparingLong(Map.Entry::getKey)).limit(TOP).toList();
        }

        private static Map<String, Object> row(Map<String, Object> link, int wins){
            Map<String, Object> row = new LinkedHashMap<>(link);
            row.put("wins", wins);
            return row;
        }
    }

    // Every track with its layouts, by name
    static List<Map<String, Object>> tracks(World world){
        Map<Long, Tally> tallies = new HashMap<>();
        for(RaceResult r : world.raceResults())
            if(!r.isSprint())   // 2.1: a track's races and winners leave out sprints
                tallies.computeIfAbsent(world.track(r.getTrackId()).getMain().getId(), k -> new Tally()).add(world, r);
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Track t : world.tracks()){
            if(t.isLayout())
                continue;
            Tally tally = tallies.getOrDefault(t.getId(), new Tally());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.getId());
            row.put("name", t.getName());
            row.put("country", t.getCountry().name());
            row.put("layouts", world.layoutsOf(t.getId()).stream().map(TrackViews::layout).toList());
            row.put("races", tally.races.size());
            row.put("last", tally.races.isEmpty() ? null : tally.last);
            rows.add(row);
        }
        rows.sort(Comparator.comparing(r -> (String) r.get("name"), java.text.Collator.getInstance(java.util.Locale.ROOT)));
        return rows;
    }

    private static Map<String, Object> layout(Track t){
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", t.getId());
        row.put("name", t.getLayoutName().orElse("Main layout"));
        row.put("type", t.getTrackType().name());
        row.put("lengthMetres", t.getLengthMetres());
        row.put("discipline", t.getDiscipline().name());
        return row;
    }

    // A track's page; a layout's ID gives its track's page with that layout picked
    static Map<String, Object> track(World world, long trackId){
        Track picked = world.track(trackId);
        Track main = picked.getMain();
        List<Track> layouts = world.layoutsOf(trackId);
        Map<Long, Tally> tallies = new HashMap<>();
        for(Track t : layouts)
            tallies.put(t.getId(), new Tally());
        Tally all = new Tally();
        List<RaceResult> results = new ArrayList<>();
        for(RaceResult r : world.raceResults())
            if(!r.isSprint() && tallies.containsKey(r.getTrackId())){
                results.add(r);
                all.add(world, r);
                tallies.get(r.getTrackId()).add(world, r);
            }
        results.sort(Comparator.comparingInt((RaceResult r) -> -r.getSeason()).thenComparingInt(r -> -r.getRound()).thenComparingLong(RaceResult::getSeriesId));

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", main.getId());
        view.put("picked", picked.isLayout() ? picked.getId() : null);
        view.put("name", main.getName());
        view.put("country", main.getCountry().name());
        view.put("rainPercent", Math.round(main.getRainChance() * 100));
        view.put("earlierNames", main.getEarlierNames().stream().map(n -> Map.of("name", n.name(), "to", n.lastSeason())).toList());
        all.into(world, view);
        List<Map<String, Object>> layoutRows = new ArrayList<>();
        for(Track t : layouts){
            Map<String, Object> row = layout(t);
            row.put("earlier", t.getEarlierLayouts().stream().map(e -> Map.of("to", e.lastSeason(), "type", e.trackType().name(), "lengthMetres", e.lengthMetres())).toList());
            tallies.get(t.getId()).into(world, row);
            layoutRows.add(row);
        }
        view.put("layouts", layoutRows);
        List<Map<String, Object>> rows = new ArrayList<>();
        for(RaceResult r : results){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("raceId", r.getId());
            row.put("year", r.getSeason());
            row.put("week", world.season(r.getSeason()).weekOf(r.getRound()));
            row.put("layoutId", r.getTrackId());
            row.put("series", world.series(r.getSeriesId()).getName(r.getSeason()));
            row.put("raceName", world.raceName(r.getSeriesId(), r.getSeason(), r.getRound()).orElse(null));
            row.put("laps", r.getTotalLaps());
            r.winner().filter(w -> w.status().isClassified()).ifPresent(w -> {
                row.put("winners", r.crewOf(w).stream().map(m -> BrowseViews.driverLink(world, m.driverId())).toList());
                row.put("team", BrowseViews.teamLink(world, w.teamId(), r.getSeason()));
            });
            r.poleSitter().ifPresent(p -> row.put("pole", BrowseViews.driverLink(world, p.driverId())));
            rows.add(row);
        }
        view.put("results", rows);
        return view;
    }
}
