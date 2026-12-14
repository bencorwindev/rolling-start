package io.rollingstart.engine;

import io.rollingstart.AcademyContract;
import io.rollingstart.ContractType;
import io.rollingstart.LegacyRules;
import io.rollingstart.Ownership;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 2.0: what each owner leaves behind, worked out from stored facts (see LegacyRules). Every team
// they own counts, and only finished seasons do.
public final class Legacy {
    public enum Kind { TEAM_TITLE, DRIVER_TITLE, WINS, PLACES, ACADEMY }
    // count: races won or places gained, else 1; driverIds: the champions or the academy driver
    public record Entry(int season, long organizationId, Kind kind, Long teamId, long seriesId, List<Long> driverIds, int count, double points){}
    // rank is null for those with too few seasons
    public record Score(long ownerId, int seasons, double points, double average, Integer rank, List<Entry> entries){}

    private Legacy(){}

    // Everyone who ever owned something, the best first
    public static Map<Long, Score> all(World world){
        LegacyRules rules = world.getRules().legacy();
        Map<Long, List<Entry>> entries = new LinkedHashMap<>();
        Map<Long, Integer> seasons = new HashMap<>();
        for(Ownership o : world.owners().ownerships())
            entries.putIfAbsent(o.ownerId(), new ArrayList<>());
        int first = world.owners().ownerships().stream().mapToInt(Ownership::startSeason).min().orElse(Integer.MAX_VALUE);
        Season before = null;
        for(Season season : world.seasons()){
            int year = season.getYear();
            if(season.isClosed() && year >= first){
                for(Ownership o : world.owners().ownerships())
                    if(o.covers(year))
                        seasons.merge(o.ownerId(), 1, Integer::sum);
                for(Series series : world.allSeries()){
                    Season last = before;
                    season.finalStandings(series.getId()).filter(t -> !t.teams().isEmpty() && !t.drivers().isEmpty()).ifPresent(table -> series(world, rules, season, last, series, table, entries));
                }
            }
            before = season;
        }
        academies(world, rules, first, entries);

        List<Score> scores = new ArrayList<>();
        entries.forEach((owner, list) -> {
            list.sort(Comparator.comparingInt(Entry::season).thenComparing(Entry::kind));
            int n = seasons.getOrDefault(owner, 0);
            double points = list.stream().mapToDouble(Entry::points).sum();
            scores.add(new Score(owner, n, points, n == 0 ? 0 : points / n, null, List.copyOf(list)));
        });
        scores.sort(Comparator.comparing((Score s) -> s.seasons() < rules.rankedAfter()).thenComparing(Comparator.comparingDouble(Score::average).reversed()).thenComparingLong(Score::ownerId));
        Map<Long, Score> ranked = new LinkedHashMap<>();
        for(int i = 0; i < scores.size(); i++){
            Score s = scores.get(i);
            ranked.put(s.ownerId(), new Score(s.ownerId(), s.seasons(), s.points(), s.average(), s.seasons() < rules.rankedAfter() ? null : i + 1, s.entries()));
        }
        return ranked;
    }

    private static void series(World world, LegacyRules rules, Season season, Season before, Series series, SeriesStandings table, Map<Long, List<Entry>> entries){
        int year = season.getYear();
        double weight = rules.tierWeight(series.getTier());
        Map<Long, Integer> wins = new HashMap<>();
        Map<Long, Long> teamOf = new HashMap<>();   // each driver's last team in the series
        int races = 0;
        for(RaceResult result : world.resultsFor(year, series.getId())){
            races++;
            for(RaceEntry e : result.getEntries())
                teamOf.put(e.driverId(), e.teamId());
            result.winner().filter(w -> w.status().isClassified()).ifPresent(w -> wins.merge(w.teamId(), 1, Integer::sum));
        }
        add(world, entries, year, Kind.TEAM_TITLE, table.teamChampion(), series, List.of(), 1, rules.teamTitle() * weight);
        Map<Long, List<Long>> champions = new LinkedHashMap<>();   // a shared car's crew is one title
        for(long d : table.driverChampions())
            if(teamOf.containsKey(d))
                champions.computeIfAbsent(teamOf.get(d), k -> new ArrayList<>()).add(d);
        champions.forEach((team, drivers) -> add(world, entries, year, Kind.DRIVER_TITLE, team, series, drivers, 1, rules.driverTitle() * weight));
        int all = races;
        wins.forEach((team, won) -> add(world, entries, year, Kind.WINS, team, series, List.of(), won, rules.wins() * won / all * weight));
        Optional<SeriesStandings> last = before == null || !before.isClosed() ? Optional.empty() : before.finalStandings(series.getId());
        if(last.isPresent())
            for(Team team : world.teams()){
                int was = last.get().teamPosition(team.getId()), now = table.teamPosition(team.getId());
                if(was > 0 && now > 0 && now < was)
                    add(world, entries, year, Kind.PLACES, team.getId(), series, List.of(), was - now, rules.place() * Math.min(rules.mostPlaces(), was - now) * weight);
            }
    }

    private static void add(World world, Map<Long, List<Entry>> entries, int year, Kind kind, long teamId, Series series, List<Long> drivers, int count, double points){
        long organization = world.team(teamId).getOrganizationId();
        world.owners().ofIn(organization, year).ifPresent(o -> entries.get(o.ownerId()).add(new Entry(year, organization, kind, teamId, series.getId(), List.copyOf(drivers), count, points)));
    }

    // Whoever owns the academy a driver came from (the last one) when they first race in a top series
    private static void academies(World world, LegacyRules rules, int first, Map<Long, List<Entry>> entries){
        Map<Long, List<AcademyContract>> places = new LinkedHashMap<>();
        for(AcademyContract a : world.academyContracts())
            places.computeIfAbsent(a.getDriverId(), k -> new ArrayList<>()).add(a);
        Set<Integer> finished = new HashSet<>();
        world.seasons().stream().filter(Season::isClosed).forEach(s -> finished.add(s.getYear()));
        places.forEach((driver, list) -> {
            Optional<SeatContract> top = world.contractsOfDriver(driver).stream()
                .filter(c -> c.getType() == ContractType.RACE && world.series(world.team(c.getTeamId()).getSeriesId()).isTopTier() && c.isActiveIn(c.getStartSeason(), c.getStartRound()))
                .min(Comparator.comparingInt(SeatContract::getStartSeason));
            if(top.isEmpty() || top.get().getStartSeason() < first || !finished.contains(top.get().getStartSeason()))
                return;
            int year = top.get().getStartSeason();
            Team team = world.team(top.get().getTeamId());
            list.stream().filter(a -> a.getJoinedSeason() < year).reduce((a, b) -> b).ifPresent(a -> world.owners().ofIn(a.getOrganizationId(), year).ifPresent(o -> entries.get(o.ownerId())
                .add(new Entry(year, a.getOrganizationId(), Kind.ACADEMY, team.getId(), team.getSeriesId(), List.of(driver), 1, rules.graduate()))));
        });
    }
}
