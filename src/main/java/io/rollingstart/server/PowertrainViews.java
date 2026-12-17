package io.rollingstart.server;

import io.rollingstart.Powertrain;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.TeamRatingSnapshot;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// 2.0: who builds whose powertrain. How good one is stays hidden, like every rating.
final class PowertrainViews {
    private PowertrainViews(){}

    // The powertrain a team has now
    static Map<String, Object> of(World world, Team team){
        return team.getPowertrainId().map(id -> view(world, id, team, null)).orElse(null);
    }

    // The powertrain a team raced in a season (null before 2.0 and in a spec series)
    static Map<String, Object> of(World world, Team team, Season season){
        if(season.specShareFor(team.getSeriesId()).isPresent())
            return null;
        Long id = season.startingTeamRating(team.getId()).map(TeamRatingSnapshot::powertrainId).orElse(null);
        return id == null ? null : view(world, id, team, season.getYear());
    }

    private static Map<String, Object> view(World world, long id, Team team, Integer year){
        Powertrain p = world.powertrain(id);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("maker", p.getOrganizationId().map(o -> Map.<String, Object>of("id", o, "name", year == null ? world.organization(o).getName() : world.organization(o).getName(year))).orElse(null));
        view.put("own", p.getOrganizationId().filter(o -> o == (year == null ? team.getOrganizationId() : team.getOrganizationId(year))).isPresent());
        view.put("electric", p.isElectric());
        return view;
    }

    // The powertrains an organization builds now, with the teams racing them
    static List<Map<String, Object>> builtBy(World world, long organizationId){
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Powertrain p : world.powertrains()){
            if(!p.isActive() || p.getOrganizationId().filter(o -> o == organizationId).isEmpty())
                continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("series", world.series(p.getSeriesId()).getName());
            row.put("electric", p.isElectric());
            row.put("since", p.getFirstSeason());
            row.put("teams", world.activeTeamsIn(p.getSeriesId()).stream().filter(t -> t.getPowertrainId().filter(id -> id == p.getId()).isPresent())
                .map(t -> BrowseViews.teamLink(world, t.getId())).toList());
            rows.add(row);
        }
        return rows;
    }

    // A headline before a season, with the team it's about, if any
    record Story(String headline, Optional<Long> teamId){}

    static List<Story> news(World world, int year){
        List<Story> stories = new ArrayList<>();
        int closed = year - 1;
        if(year == world.getFirstYear())
            return stories;
        Optional<Season> before = world.seasons().stream().filter(s -> s.getYear() == closed).findFirst();
        Optional<Season> now = world.seasons().stream().filter(s -> s.getYear() == year).findFirst();
        for(Series series : world.allSeries()){
            List<Powertrain> made = world.powertrainsOf(series.getId());
            List<Powertrain> started = made.stream().filter(p -> p.getFirstSeason() == year && !p.isIndependent()).toList();
            List<Powertrain> stopped = made.stream().filter(p -> !p.isActive() && p.getLastSeason() == closed && p.getFirstSeason() < year && !p.isIndependent()).toList();
            String name = series.getName(year);
            if(made.stream().anyMatch(p -> p.getFirstSeason() == year) && made.stream().noneMatch(p -> p.getFirstSeason() < year)){
                if(!started.isEmpty())   // the series' first powertrains: one line for them all
                    stories.add(new Story(list(started.stream().map(p -> maker(world, p, year)).toList()) + (started.size() == 1 ? " builds" : " build") + " the first powertrains for the " + name, Optional.empty()));
                continue;
            }
            boolean changedKind = made.stream().anyMatch(p -> p.getFirstSeason() == year && made.stream().anyMatch(q -> q.getLastSeason() == closed && q.isElectric() != p.isElectric()));
            if(changedKind)
                stories.add(new Story("The " + name + (made.stream().anyMatch(p -> p.getFirstSeason() == year && p.isElectric()) ? " goes electric" : " leaves electric powertrains behind") + ", so every maker starts afresh", Optional.empty()));
            for(Powertrain p : started)
                if(stopped.stream().noneMatch(q -> q.getOrganizationId().equals(p.getOrganizationId())))
                    stories.add(new Story(maker(world, p, year) + " starts building powertrains for the " + name, Optional.empty()));
            for(Powertrain p : stopped)
                if(started.stream().noneMatch(q -> q.getOrganizationId().equals(p.getOrganizationId())))
                    stories.add(new Story(maker(world, p, closed) + " stops building powertrains for the " + name, Optional.empty()));
            if(changedKind || !series.isTopTier() || before.isEmpty())
                continue;
            for(Team team : world.teams()){   // changes of supplier, in the top tier
                if(team.getSeriesId() != series.getId())
                    continue;
                Long old = before.get().startingTeamRating(team.getId()).map(TeamRatingSnapshot::powertrainId).orElse(null);
                Long current = now.isPresent() ? now.get().startingTeamRating(team.getId()).map(TeamRatingSnapshot::powertrainId).orElse(null)
                    : team.getStatus() == TeamStatus.ACTIVE ? team.getPowertrainId().orElse(null) : null;
                if(old != null && current != null && !old.equals(current) && world.powertrain(current).getOrganizationId().filter(o -> o == team.getOrganizationId(year)).isEmpty())
                    stories.add(new Story(team.getName(year) + " switches from " + supplier(world, world.powertrain(old), closed) + " to " + supplier(world, world.powertrain(current), year) + " powertrains", Optional.of(team.getId())));
            }
        }
        return stories;
    }

    private static String maker(World world, Powertrain p, int year){
        return world.organization(p.getOrganizationId().get()).getName(year);
    }

    private static String supplier(World world, Powertrain p, int year){
        return p.isIndependent() ? "independent" : maker(world, p, year);
    }

    private static String list(List<String> names){
        return names.size() == 1 ? names.get(0) : String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }
}
