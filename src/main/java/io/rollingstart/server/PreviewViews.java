package io.rollingstart.server;

import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.Season;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import io.rollingstart.engine.Contenders;
import io.rollingstart.engine.Dynasties;
import io.rollingstart.engine.HallOfFame;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

// 1.4: the preview of a season in one series, as it stood before round 1: who defends, who's
// tipped, who moved, what's new and which newcomers to watch. Only from public facts, never
// ratings. Every season after the first has one, so old ones can be looked back on.
final class PreviewViews {
    private static final int WATCHED = 3;
    private static final int WATCH_AGE = 25;
    private static final int STRONG = 10;   // a result worth a mention: the top ten

    private PreviewViews(){}

    static Map<String, Object> preview(World world, Integer wantedYear, Long wantedSeries){
        List<Integer> years = world.seasons().stream().map(Season::getYear).filter(y -> y > world.getFirstYear()).sorted().toList();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("years", years);
        if(years.isEmpty())
            return view;
        int year = wantedYear != null && years.contains(wantedYear) ? wantedYear : years.get(years.size() - 1);
        Season season = season(world, year);
        List<Series> raced = world.allSeries().stream().filter(s -> season.getCalendars().containsKey(s.getId())).toList();
        view.put("year", year);
        view.put("series", raced.stream().sorted(Comparator.comparingDouble((Series s) -> -world.pyramid(s.getPyramidId()).getPrestige()).thenComparing(Series::getPyramidId)
            .thenComparing(Series::getTier).thenComparing(Series::getId)).map(s -> Map.of("id", s.getId(), "name", s.getName(year), "pyramid", world.pyramid(s.getPyramidId()).getName(year))).toList());
        @SuppressWarnings("unchecked")
        long first = (long) ((List<Map<String, Object>>) view.get("series")).get(0).get("id");
        Series series = raced.stream().filter(s -> wantedSeries != null && s.getId() == wantedSeries).findFirst().orElse(world.series(first));
        view.put("picked", series.getId());

        Optional<Season> before = world.seasons().stream().filter(s -> s.getYear() == year - 1).findFirst();
        Optional<SeriesStandings> last = Contenders.table(world, year - 1, series.getId());
        Optional<SeriesStandings> outcome = Contenders.table(world, year, series.getId());
        Map<Long, Contenders.Form> form = Contenders.form(world, year - 1, series.getId());
        int lastRound = before.map(Season::roundCount).orElse(0);

        view.put("newSeries", last.isEmpty());
        view.put("champions", last.map(t -> champions(world, series, year, t)).orElse(null));
        view.put("contenders", Contenders.tips(world, year, series).stream().limit(Contenders.TIPPED).map(c -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("drivers", c.drivers().stream().map(d -> BrowseViews.driverLink(world, d)).toList());
            row.put("team", BrowseViews.teamLink(world, c.teamId(), year));
            List<String> why = new ArrayList<>();
            c.drivers().stream().filter(form::containsKey).max(Comparator.comparingDouble(d -> form.get(d).value())).ifPresent(d -> why.add(formText(world, form.get(d), series, year)));
            int place = last.map(t -> t.teamPosition(c.teamId())).orElse(0);
            if(place > 0)
                why.add("team " + (place == 1 ? "champions" : NewsViews.ordinal(place)));
            row.put("why", String.join(" · ", why));
            row.put("won", outcome.map(t -> c.drivers().stream().anyMatch(t::isDriverChampion)).orElse(false));
            return row;
        }).toList());

        // Race seats now against race seats at the end of last season
        Map<Long, Long> now = new TreeMap<>(), then = new TreeMap<>();   // driver -> team
        for(Team team : world.teams())
            if(team.getSeriesId() == series.getId()){
                world.raceDriversOf(team.getId(), year, 1).forEach(d -> now.put(d, team.getId()));
                if(lastRound > 0)
                    world.raceDriversOf(team.getId(), year - 1, lastRound).forEach(d -> then.put(d, team.getId()));
            }
        List<Map<String, Object>> switched = new ArrayList<>(), arrived = new ArrayList<>(), left = new ArrayList<>();
        for(Map.Entry<Long, Long> seat : now.entrySet()){
            Long old = then.get(seat.getKey());
            if(old == null){
                Optional<Long> elsewhere = lastRound == 0 ? Optional.empty() : world.raceContractOf(seat.getKey(), year - 1, lastRound).map(SeatContract::getTeamId);
                String from = elsewhere.map(t -> "from " + world.team(t).getName(year - 1) + " (" + world.series(world.team(t).getSeriesId()).getName(year - 1) + ")")
                    .orElse(world.driver(seat.getKey()).getDebutSeason() == year ? "rookie" : "no race seat last season");
                arrived.add(move(world, seat.getKey(), seat.getValue(), year, from));
            }
            else if(!old.equals(seat.getValue()))
                switched.add(move(world, seat.getKey(), seat.getValue(), year, "from " + world.team(old).getName(year - 1)));
        }
        for(Map.Entry<Long, Long> seat : then.entrySet())
            if(!now.containsKey(seat.getKey())){
                Driver d = world.driver(seat.getKey());
                String to = world.raceContractOf(d.getId(), year, 1).map(c -> "to " + world.team(c.getTeamId()).getName(year) + " (" + world.series(world.team(c.getTeamId()).getSeriesId()).getName(year) + ")")
                    .orElse(d.getStatus() == DriverStatus.RETIRED && d.getRetiredSeason() == year - 1 ? "retired" : "no race seat");
                left.add(move(world, d.getId(), seat.getValue(), year - 1, to));
            }
        view.put("switched", switched);
        view.put("arrived", arrived);
        view.put("left", left);

        view.put("newTeams", world.teams().stream().filter(t -> t.getSeriesId() == series.getId() && t.getFirstSeason() == year).map(t -> BrowseViews.teamLink(world, t.getId(), year)).toList());
        view.put("goneTeams", world.teams().stream().filter(t -> t.getSeriesId() == series.getId() && t.getStatus() == TeamStatus.FOLDED && t.getFoldedSeason() == year - 1)
            .map(t -> BrowseViews.teamLink(world, t.getId(), year - 1)).toList());
        Set<Long> tracks = new LinkedHashSet<>(season.calendarFor(series.getId()));
        Set<Long> oldTracks = before.filter(s -> s.getCalendars().containsKey(series.getId())).map(s -> (Set<Long>) new LinkedHashSet<>(s.calendarFor(series.getId()))).orElse(Set.of());
        view.put("races", season.mainRaceCount(series.getId()));   // 2.1: sprints aside
        view.put("newTracks", oldTracks.isEmpty() ? List.of() : tracks.stream().filter(t -> !oldTracks.contains(t)).map(t -> trackLink(world, t, year)).toList());
        view.put("goneTracks", oldTracks.stream().filter(t -> !tracks.contains(t)).map(t -> trackLink(world, t, year - 1)).toList());
        view.put("watch", watch(world, year, series, now, form));
        return view;
    }

    private static Season season(World world, int year){
        return world.seasons().stream().filter(s -> s.getYear() == year).findFirst().orElseThrow();
    }

    // Last season's champions, and a dynasty they have going
    private static Map<String, Object> champions(World world, Series series, int year, SeriesStandings last){
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("drivers", last.driverChampions().stream().map(d -> {
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.driverLink(world, d));
            Driver driver = world.driver(d);
            Optional<SeatContract> seat = world.raceContractOf(d, year, 1);
            row.put("note", seat.map(c -> world.team(c.getTeamId()).getSeriesId() == series.getId() ? "back with " + world.team(c.getTeamId()).getName(year)
                    : "now in the " + world.series(world.team(c.getTeamId()).getSeriesId()).getName(year))
                .orElse(driver.getStatus() == DriverStatus.RETIRED && driver.getRetiredSeason() == year - 1 ? "retired" : "no race seat"));
            return row;
        }).toList());
        view.put("team", BrowseViews.teamLink(world, last.teamChampion(), year - 1));
        List<String> dynasties = new ArrayList<>();
        for(Dynasties.TitleRun run : Dynasties.titleRuns(world, series)){
            int count = year - run.from();   // titles up to last season, however long the run became
            if(run.to() >= year - 1 && count >= Dynasties.TITLES)
                dynasties.add((run.team() ? world.team(run.holder()).getName(year - 1) + " have won the last " + count + " teams' titles" : world.driver(run.holder()).getName() + " has won the last " + count + " titles"));
        }
        view.put("dynasties", dynasties);
        return view;
    }

    private static String formText(World world, Contenders.Form form, Series series, int year){
        String place = form.position() == 1 ? "champion" : NewsViews.ordinal(form.position());
        return place + (form.seriesId() == series.getId() ? " last season" : " in the " + world.series(form.seriesId()).getName(year - 1));
    }

    // Young drivers in their first seat at this level: the best results below first, then academy juniors
    private static List<Map<String, Object>> watch(World world, int year, Series series, Map<Long, Long> seats, Map<Long, Contenders.Form> form){
        double weight = HallOfFame.weight(world, series.getId());
        Set<Long> experienced = new LinkedHashSet<>();   // raced here, or as high, before
        for(Series s : world.allSeries())
            if(s.getId() == series.getId() || HallOfFame.weight(world, s.getId()) >= weight)
                for(Season season : world.seasons())
                    if(season.getYear() < year)
                        world.resultsFor(season.getYear(), s.getId()).forEach(r -> r.getEntries().forEach(e -> experienced.add(e.driverId())));
        java.util.function.Predicate<Long> strong = d -> form.containsKey(d) && form.get(d).position() <= STRONG;
        List<Long> young = seats.keySet().stream().filter(d -> !experienced.contains(d) && world.driver(d).ageAtThisTime(year) <= WATCH_AGE)
            .filter(d -> strong.test(d) || world.academyOf(d, year).isPresent())
            .sorted(Comparator.comparingDouble((Long d) -> strong.test(d) ? -form.get(d).value() : 0).thenComparing(d -> world.academyOf(d, year).isEmpty())
                .thenComparing(d -> world.driver(d).ageAtThisTime(year)).thenComparing(d -> d)).limit(WATCHED).toList();
        return young.stream().map(d -> {
            List<String> why = new ArrayList<>();
            why.add(world.driver(d).ageAtThisTime(year) + " years old");
            if(strong.test(d))
                why.add(formText(world, form.get(d), series, year));
            world.academyOf(d, year).ifPresent(a -> why.add(world.organization(a.getOrganizationId()).getName(year) + " academy"));
            return move(world, d, seats.get(d), year, String.join(" · ", why));
        }).toList();
    }

    private static Map<String, Object> move(World world, long driver, long team, int year, String note){
        return Map.of("driver", BrowseViews.driverLink(world, driver), "team", BrowseViews.teamLink(world, team, year), "note", note);
    }

    private static Map<String, Object> trackLink(World world, long track, int year){
        return Map.of("id", track, "name", world.track(track).getName(year), "country", world.track(track).getCountry().name());
    }
}
