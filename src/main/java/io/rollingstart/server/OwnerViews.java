package io.rollingstart.server;

import io.rollingstart.Gender;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.Owner;
import io.rollingstart.OwnerTransfer;
import io.rollingstart.Owners;
import io.rollingstart.Ownership;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.World;
import io.rollingstart.engine.Legacy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

// 2.0: the people who own organizations, and what their teams won while they did
final class OwnerViews {
    private OwnerViews(){}

    // A team title, a drivers' title for one of their drivers, or a race win
    private static final class Tally {
        int teamTitles, driverTitles, topTitles, wins;
        int titles(){
            return teamTitles + driverTitles;
        }
    }

    static Map<String, Object> link(Owner o){
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", o.getId());
        view.put("name", o.getName());
        view.put("nationality", o.getNationality().name());
        view.put("formerDriver", o.getDriverId().isPresent());
        return view;
    }

    static Map<String, Object> ofOrganization(World world, long organizationId){
        return world.owners().currentOf(organizationId).map(o -> link(world.owners().owner(o.ownerId()))).orElse(null);
    }

    // What every ownership (by ID) has won so far
    private static Map<Long, Tally> tallies(World world){
        Map<Long, Tally> tallies = new HashMap<>();
        Owners owners = world.owners();
        owners.ownerships().forEach(o -> tallies.put(o.id(), new Tally()));
        int first = owners.ownerships().stream().mapToInt(Ownership::startSeason).min().orElse(Integer.MAX_VALUE);
        for(Season season : world.seasons()){
            int year = season.getYear();
            if(year < first)
                continue;
            Map<Long, Tally> byTeam = new HashMap<>();
            world.teams().forEach(t -> owners.ofIn(t.getOrganizationId(year), year).ifPresent(o -> byTeam.put(t.getId(), tallies.get(o.id()))));
            for(Series series : world.allSeries()){
                Map<Long, Long> teamOf = new HashMap<>();   // each driver's last team in the series
                for(RaceResult result : world.resultsFor(year, series.getId())){
                    for(RaceEntry e : result.getEntries())
                        teamOf.put(e.driverId(), e.teamId());
                    result.raceWinner().map(w -> byTeam.get(w.teamId())).ifPresent(t -> t.wins++);
                }
                Optional<SeriesStandings> table = season.finalStandings(series.getId());
                if(table.isEmpty())
                    continue;
                Tally team = byTeam.get(table.get().teamChampion());
                if(team != null){
                    team.teamTitles++;
                    team.topTitles += series.isTopTier() ? 1 : 0;
                }
                for(long champion : table.get().driverChampions()){
                    Tally drivers = byTeam.get(teamOf.get(champion));
                    if(drivers != null){
                        drivers.driverTitles++;
                        drivers.topTitles += series.isTopTier() ? 1 : 0;
                    }
                }
            }
        }
        return tallies;
    }

    private static void put(Map<String, Object> view, Tally t){
        view.put("teamTitles", t.teamTitles);
        view.put("driverTitles", t.driverTitles);
        view.put("topTitles", t.topTitles);
        view.put("wins", t.wins);
    }
    private static Tally sum(World world, long ownerId, Map<Long, Tally> tallies){
        Tally all = new Tally();
        for(Ownership o : world.owners().ownershipsOf(ownerId)){
            Tally t = tallies.get(o.id());
            all.teamTitles += t.teamTitles;
            all.driverTitles += t.driverTitles;
            all.topTitles += t.topTitles;
            all.wins += t.wins;
        }
        return all;
    }

    // Everyone, most titles first
    static List<Map<String, Object>> owners(World world){
        Map<Long, Tally> tallies = tallies(world);
        Map<Long, Tally> totals = new HashMap<>();
        world.owners().all().forEach(o -> totals.put(o.getId(), sum(world, o.getId(), tallies)));
        Map<Long, Legacy.Score> legacy = world.player().isPresent() ? Legacy.all(world) : Map.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        world.owners().all().stream().filter(o -> !world.owners().ownershipsOf(o.getId()).isEmpty())
            .sorted(Comparator.comparingInt((Owner o) -> -totals.get(o.getId()).titles()).thenComparingInt(o -> -totals.get(o.getId()).wins).thenComparingLong(Owner::getId))
            .forEach(o -> {
                List<Ownership> all = world.owners().ownershipsOf(o.getId());
                Ownership last = all.get(all.size() - 1);
                Map<String, Object> row = link(o);
                row.put("organization", organization(world, last));
                row.put("from", all.get(0).startSeason());
                row.put("to", last.endSeason());
                row.put("current", last.current());
                put(row, totals.get(o.getId()));
                if(legacy.containsKey(o.getId())){
                    row.put("legacy", legacy.get(o.getId()).seasons() == 0 ? null : rounded(legacy.get(o.getId()).average()));
                    row.put("rank", legacy.get(o.getId()).rank());
                }
                row.put("you", isPlayer(world, o.getId()));
                rows.add(row);
            });
        return rows;
    }

    private static boolean isPlayer(World world, long ownerId){
        return world.player().filter(p -> p.getOwnerId() == ownerId || p.getEarlierOwners().contains(ownerId)).isPresent();
    }
    private static double rounded(double points){
        return Math.round(points * 10) / 10.0;
    }

    // Organization mode: an owner's score, and the record it comes from, newest season first
    static Map<String, Object> legacy(World world, long ownerId){
        world.requirePlayer();
        world.owners().owner(ownerId);
        Map<Long, Legacy.Score> all = Legacy.all(world);
        Legacy.Score score = all.get(ownerId);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("rankedAfter", world.getRules().legacy().rankedAfter());
        view.put("ranked", all.values().stream().filter(s -> s.rank() != null).count());
        view.put("seasons", score == null ? 0 : score.seasons());
        view.put("average", score == null || score.seasons() == 0 ? null : rounded(score.average()));
        view.put("points", score == null ? 0 : rounded(score.points()));
        view.put("rank", score == null ? null : score.rank());
        Map<Integer, List<Legacy.Entry>> years = new java.util.TreeMap<>(Comparator.reverseOrder());
        for(Ownership o : world.owners().ownershipsOf(ownerId))   // quiet seasons too
            world.seasons().stream().filter(s -> s.isClosed() && o.covers(s.getYear())).forEach(s -> years.put(s.getYear(), new ArrayList<>()));
        if(score != null)
            score.entries().forEach(e -> years.get(e.season()).add(e));
        view.put("record", years.entrySet().stream().map(y -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("year", y.getKey());
            row.put("points", rounded(y.getValue().stream().mapToDouble(Legacy.Entry::points).sum()));
            row.put("entries", y.getValue().stream().map(e -> {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("kind", e.kind().name());
                entry.put("team", BrowseViews.teamLink(world, e.teamId(), e.season()));
                entry.put("series", world.series(e.seriesId()).getName(e.season()));
                entry.put("drivers", e.driverIds().stream().map(d -> BrowseViews.driverLink(world, d)).toList());
                entry.put("count", e.count());
                entry.put("points", rounded(e.points()));
                return entry;
            }).toList());
            return row;
        }).toList());
        return view;
    }

    // Everyone in an owner's family who owned something, from the first, and what they won together
    static Map<String, Object> family(World world, long ownerId){
        Owners owners = world.owners();
        Owner first = owners.owner(ownerId);
        while(first.getParentId().isPresent())
            first = owners.owner(first.getParentId().get());
        Map<Long, Tally> tallies = tallies(world);
        Map<Long, Legacy.Score> legacy = world.player().isPresent() ? Legacy.all(world) : Map.of();
        Map<Long, Integer> generations = new LinkedHashMap<>();
        generations.put(first.getId(), 1);
        for(Owner o : owners.all())   // children always come after their parents
            if(o.getParentId().filter(generations::containsKey).isPresent())
                generations.put(o.getId(), generations.get(o.getParentId().get()) + 1);
        Tally total = new Tally();
        int seasons = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for(long id : generations.keySet()){
            Tally t = sum(world, id, tallies);
            int years = seasons(world, id);
            total.teamTitles += t.teamTitles;
            total.driverTitles += t.driverTitles;
            total.topTitles += t.topTitles;
            total.wins += t.wins;
            seasons += years;
            Map<String, Object> row = link(owners.owner(id));
            List<Ownership> all = owners.ownershipsOf(id);
            row.put("generation", generations.get(id));
            row.put("from", all.isEmpty() ? null : all.get(0).startSeason());
            row.put("to", all.isEmpty() ? null : all.get(all.size() - 1).endSeason());
            row.put("organizations", all.stream().map(o -> organization(world, o)).distinct().toList());
            row.put("seasons", years);
            put(row, t);
            Legacy.Score score = legacy.get(id);
            row.put("legacy", score == null || score.seasons() == 0 ? null : rounded(score.average()));
            rows.add(row);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("first", link(first));
        view.put("surname", new io.rollingstart.engine.NameGenerator().surnameOf(first.getName(), first.getNationality()));
        view.put("owners", rows);
        view.put("seasons", seasons);
        put(view, total);
        return view;
    }
    private static int seasons(World world, long ownerId){
        return world.owners().ownershipsOf(ownerId).stream().mapToInt(x -> Math.max(0, (x.current() ? lastRaced(world) : x.endSeason()) - x.startSeason() + 1)).sum();
    }

    private static Map<String, Object> organization(World world, Ownership o){
        Map<String, Object> view = new LinkedHashMap<>();
        Organization organization = world.organization(o.organizationId());
        view.put("id", organization.getId());
        view.put("name", o.current() ? organization.getName() : organization.getName(o.endSeason()));
        return view;
    }

    static Map<String, Object> owner(World world, long id){
        Owners owners = world.owners();
        Owner o = owners.owner(id);
        boolean current = owners.isOwner(id);
        List<Ownership> all = owners.ownershipsOf(id);
        int year = current || all.isEmpty() ? BrowseViews.currentYear(world) : all.get(all.size() - 1).endSeason();
        Map<Long, Tally> tallies = tallies(world);
        Map<String, Object> view = link(o);
        view.put("nationalityName", o.getNationality().getDisplayName());
        view.put("born", o.getYearOfBirth());
        view.put("age", o.ageIn(year));
        view.put("current", current);
        view.put("you", isPlayer(world, id));
        view.put("style", owners.styleOf(id).map(s -> s.getDisplayName()).orElse(null));
        view.put("fortune", current ? o.getFortune() : null);
        view.put("driver", o.getDriverId().map(d -> BrowseViews.driverLink(world, d)).orElse(null));
        view.put("parent", o.getParentId().map(p -> link(owners.owner(p))).orElse(null));
        view.put("heirs", owners.all().stream().filter(h -> h.getParentId().filter(p -> p == id).isPresent()).map(OwnerViews::link).toList());
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Ownership x : all){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("organization", organization(world, x));
            describe(row, x);
            put(row, tallies.get(x.id()));
            row.put("teams", world.teams().stream()
                .filter(t -> hadTeam(t, x))
                .filter(t -> t.getFirstSeason() <= (x.current() ? Integer.MAX_VALUE : x.endSeason()) && (t.getStatus() == io.rollingstart.TeamStatus.ACTIVE || t.getFoldedSeason() >= x.startSeason()))
                .map(t -> {
                    Map<String, Object> team = new LinkedHashMap<>(BrowseViews.teamLink(world, t.getId()));
                    team.put("series", world.series(t.getSeriesId()).getName());
                    return team;
                }).toList());
            rows.add(row);
        }
        view.put("ownerships", rows);
        Map<String, Object> stats = new LinkedHashMap<>();
        put(stats, sum(world, id, tallies));
        stats.put("seasons", seasons(world, id));
        view.put("stats", stats);
        view.put("transfers", owners.transfers().stream().filter(t -> t.ownerId() == id)
            .map(t -> Map.of("year", t.season(), "organization", BrowseViews.orgLink(world, t.organizationId()), "amount", t.amount())).toList());
        return view;
    }

    // 2.1: whether the team was the organization's for any of the seasons the ownership covers
    private static boolean hadTeam(io.rollingstart.Team t, Ownership x){
        if(x.current() && t.getOrganizationId() == x.organizationId())
            return true;
        int from = t.getFirstSeason();
        for(io.rollingstart.TeamSale s : t.getSales()){
            if(s.fromOrganizationId() == x.organizationId() && s.season() > x.startSeason() && (x.current() || from <= x.endSeason()))
                return true;
            from = s.season();
        }
        return t.getOrganizationId() == x.organizationId() && (x.current() || from <= x.endSeason());
    }

    private static int lastRaced(World world){
        return world.currentSeason().map(Season::getYear).orElse(world.getFirstYear() - 1);
    }

    private static void describe(Map<String, Object> row, Ownership o){
        row.put("from", o.startSeason());
        row.put("to", o.endSeason());
        row.put("price", o.price() > 0 ? o.price() : null);
        row.put("start", switch(o.start()){
            case FIRST -> null;
            case FOUNDED -> "founded it";
            case INHERITED -> "inherited it";
            case BOUGHT -> "bought it";
            case RESCUED -> "bought it in debt";
        });
        row.put("end", o.ended() == null ? null : switch(o.ended()){
            case RETIRED -> "retired";
            case SOLD -> "sold it";
            case SOLD_IN_DEBT -> "sold it in debt";
            case CLOSED -> "it closed";
        });
    }

    // An organization's owners, newest first
    static List<Map<String, Object>> history(World world, long organizationId){
        List<Ownership> all = world.owners().of(organizationId);
        if(all.isEmpty())
            return List.of();
        Map<Long, Tally> tallies = tallies(world);
        List<Map<String, Object>> rows = new ArrayList<>();
        for(int i = all.size() - 1; i >= 0; i--){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("owner", link(world.owners().owner(all.get(i).ownerId())));
            describe(row, all.get(i));
            put(row, tallies.get(all.get(i).id()));
            rows.add(row);
        }
        return rows;
    }

    record Story(String headline, long organizationId, List<Long> ownerIds){}

    // Before a season: organizations that changed hands, former drivers who founded one, and owners who saved theirs
    static List<Story> news(World world, int year){
        Owners owners = world.owners();
        List<Story> stories = new ArrayList<>();
        for(Ownership o : owners.ownerships()){
            if(o.startSeason() != year)
                continue;
            Owner now = owners.owner(o.ownerId());
            String organization = world.organization(o.organizationId()).getName(year), who = introduce(world, now);
            if(o.start() == Ownership.Start.FOUNDED && now.getDriverId().isPresent())
                stories.add(new Story(who + " founds " + organization, o.organizationId(), List.of(now.getId())));
            if(o.start() == Ownership.Start.FIRST || o.start() == Ownership.Start.FOUNDED)
                continue;
            List<Ownership> all = owners.of(o.organizationId());
            Ownership last = all.get(all.indexOf(o) - 1);
            Owner before = owners.owner(last.ownerId());
            String headline = switch(o.start()){
                case INHERITED -> before.getName() + " retires and hands " + organization + " to their " + (now.getGender() == Gender.FEMALE ? "daughter " : "son ") + now.getName();
                case RESCUED -> who + " buys " + organization + " and pays off its debt";
                default -> last.ended() == Ownership.End.RETIRED ? before.getName() + " retires and sells " + organization + " to " + lowerFirst(who, now)
                    : who + " buys " + organization + " from " + before.getName();
            };
            stories.add(new Story(headline, o.organizationId(), List.of(before.getId(), now.getId())));
        }
        for(OwnerTransfer t : owners.transfers())
            if(t.season() == year - 1 && t.amount() > 0 && owners.ownershipsOf(t.ownerId()).stream()
                    .noneMatch(o -> o.organizationId() == t.organizationId() && o.startSeason() == year && o.start() == Ownership.Start.RESCUED))
                stories.add(new Story(owners.owner(t.ownerId()).getName() + " puts " + money(t.amount()) + " of their own into " + world.organization(t.organizationId()).getName(year)
                    + " to save it from cuts", t.organizationId(), List.of(t.ownerId())));
        return stories;
    }

    private static String introduce(World world, Owner o){
        return o.getDriverId().map(d -> (world.careerStats(d).championships() > 0 ? "Former champion " : "Former driver ") + o.getName()).orElse(o.getName());
    }
    private static String lowerFirst(String who, Owner o){
        return o.getDriverId().isPresent() ? "f" + who.substring(1) : who;
    }
    private static String money(long amount){
        return amount >= 1_000_000 ? String.format(Locale.ROOT, "$%.1fM", amount / 1e6) : "$" + Math.round(amount / 1e3) + "k";
    }

    static Nationality nationality(String code){
        for(Nationality n : Nationality.values())
            if(n.name().equals(code))
                return n;
        throw new IllegalArgumentException("Unknown nationality");
    }
}
