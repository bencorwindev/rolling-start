package io.rollingstart.server;

import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Organization;
import io.rollingstart.Owner;
import io.rollingstart.Player;
import io.rollingstart.RankedStanding;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import io.rollingstart.engine.OwnerEngine;
import io.rollingstart.engine.PlayerEngine;
import io.rollingstart.engine.Succession;
import io.rollingstart.engine.TeamGenerator;
import io.rollingstart.engine.TeamMarket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// 2.0, Organization mode: the player, their organization and teams, what they can do now, and
// the stars their scouts give drivers. Commissioner careers have none of this.
final class PlayerViews {
    private PlayerViews(){}

    // For the header and home page; null in the commissioner's game
    static Map<String, Object> summary(World world){
        if(world.player().isEmpty())
            return null;
        Player player = world.player().get();
        Owner owner = world.owners().owner(player.getOwnerId());
        Map<String, Object> view = OwnerViews.link(owner);
        view.put("age", owner.ageIn(world.signingYear()));
        view.put("money", PlayerEngine.money(world));
        view.put("style", player.getStyle().name());
        view.put("retired", player.isRetired());
        view.put("readyMade", player.isReadyMade());
        view.put("organization", world.playerOrganization().map(o -> BrowseViews.orgLink(world, o.getId())).orElse(null));
        return view;
    }

    static Map<String, Object> player(World world){
        Player player = world.requirePlayer();
        Map<String, Object> view = summary(world);
        view.put("styles", styles());
        view.put("mayFound", !player.isRetired() && world.playerOrganization().isEmpty() && PlayerEngine.mayFoundNow(world));
        view.put("pastOrganizations", !world.owners().ownershipsOf(player.getOwnerId()).isEmpty() || !player.getEarlierOwners().isEmpty());
        view.put("earlierOwners", player.getEarlierOwners().stream().map(o -> OwnerViews.link(world.owners().owner(o))).toList());
        view.put("sale", sale(world));
        view.put("retiring", retiring(world, player, owner(world, player)));
        if(world.playerOrganization().isPresent())
            view.put("own", organization(world, world.playerOrganization().get()));
        else if((boolean) view.get("mayFound")){
            long money = PlayerEngine.money(world);
            List<Map<String, Object>> series = new ArrayList<>();
            for(Series s : world.allSeries()){
                Map<String, Object> row = new LinkedHashMap<>();
                int teams = world.activeTeamsIn(s.getId()).size();
                long cost = TeamGenerator.startingBalance(world, s.getId());
                row.put("id", s.getId());
                row.put("name", s.getName());
                row.put("pyramid", world.pyramid(s.getPyramidId()).getName());
                row.put("tier", s.getTier());
                row.put("teams", teams);
                row.put("maxTeams", s.getMaxTeams());
                row.put("cost", cost);
                row.put("open", teams < s.getMaxTeams());
                row.put("affordable", cost <= money);
                series.add(row);
            }
            view.put("series", series);
            view.put("offers", PlayerEngine.offers(world).stream().map(o -> {
                Organization organization = world.organization(o.organizationId());
                Map<String, Object> row = new LinkedHashMap<>(BrowseViews.orgLink(world, o.organizationId()));
                row.put("price", o.price());
                row.put("affordable", o.price() <= money);
                row.put("balance", organization.getBalance());
                row.put("teams", world.activeTeamsOf(o.organizationId()).stream().map(t -> {
                    Map<String, Object> team = new LinkedHashMap<>(BrowseViews.teamLink(world, t.getId()));
                    team.put("series", world.series(t.getSeriesId()).getName());
                    return team;
                }).toList());
                return row;
            }).toList());
        }
        return view;
    }

    private static Owner owner(World world, Player player){
        return world.owners().owner(player.getOwnerId());
    }
    // Selling the organization this offseason
    private static Map<String, Object> sale(World world){
        Map<String, Object> view = new LinkedHashMap<>();
        java.util.Optional<String> why = Succession.whyNotSell(world);
        view.put("whyNot", why.orElse(null));
        if(why.isPresent())
            return view;
        view.put("usual", OwnerEngine.salePrice(world, world.playerOrganization().get()));
        view.put("looked", Succession.offer(world).isPresent());
        Succession.offer(world).filter(o -> o.price() != null).ifPresent(o -> {
            view.put("offer", Succession.worth(world, o));
            view.put("unasked", o.unasked());
        });
        return view;
    }
    private static Map<String, Object> retiring(World world, Player player, Owner owner){
        Map<String, Object> view = new LinkedHashMap<>();
        boolean open = world.offseasonStep() == 4 && !world.newTeamsPlanned();
        view.put("whyNot", Succession.whyNotRetire(world).orElse(null));
        view.put("must", Succession.mustRetire(world));
        view.put("startAgain", open && player.isRetired());
        if(open){
            view.put("heirAges", player.isRetired() ? null : Succession.heirAges(world).orElse(null));
            view.put("surname", new io.rollingstart.engine.NameGenerator().surnameOf(owner.getName(), owner.getNationality()));
            view.put("modest", PlayerEngine.startingMoney(world, io.rollingstart.StartingMoney.MODEST));
        }
        return view;
    }

    private static Map<String, Object> organization(World world, Organization o){
        Map<String, Object> view = new LinkedHashMap<>(BrowseViews.orgLink(world, o.getId()));
        view.put("areas", java.util.Arrays.stream(io.rollingstart.StaffArea.values()).map(a -> Map.of("code", a.name(), "name", a.getDisplayName(), "yours", world.playerRuns(a, o.getId()))).toList());
        view.put("whyNoTeam", PlayerEngine.whyNoTeam(world).orElse(null));
        if(PlayerEngine.whyNoTeam(world).isEmpty())
            view.put("newTeams", world.allSeries().stream().map(s -> {
                int racing = world.activeTeamsIn(s.getId()).size();
                long cost = TeamGenerator.startingBalance(world, s.getId());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", s.getId());
                row.put("name", s.getName());
                row.put("pyramid", world.pyramid(s.getPyramidId()).getName());
                row.put("tier", s.getTier());
                row.put("teams", racing);
                row.put("maxTeams", s.getMaxTeams());
                row.put("cost", cost);
                row.put("open", racing < s.getMaxTeams());
                row.put("affordable", cost <= o.getBalance());
                row.put("whyNot", io.rollingstart.engine.VoteEngine.whyNotJoin(world, s.getId()).orElse(null));
                row.put("vote", io.rollingstart.engine.VoteEngine.needsVote(world, s.getId()));
                row.put("fee", Math.round(world.getRules().votes().entryFee() * cost / world.getRules().generation().startingBalanceThresholds()));
                return row;
            }).toList());
        boolean pause = world.phase() == World.Phase.OFFSEASON && world.offseasonStep() == 4 && !world.newTeamsPlanned();
        view.put("buyouts", world.getBuyouts().stream().filter(b -> world.team(b.fromTeamId()).getOrganizationId(b.season()) == o.getId() || world.team(b.toTeamId()).getOrganizationId(b.season()) == o.getId()).map(b -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("season", b.season());
            row.put("driver", BrowseViews.driverLink(world, b.driverId()));
            row.put("from", BrowseViews.teamLink(world, b.fromTeamId()));
            row.put("to", BrowseViews.teamLink(world, b.toTeamId()));
            row.put("amount", world.team(b.fromTeamId()).getOrganizationId(b.season()) == o.getId() ? b.amount() : -b.amount());
            return row;
        }).toList());
        view.put("balance", o.getBalance());
        view.put("cutsBelow", -world.organizationDebtThreshold(o.getId()));
        if(pause)
            view.put("trade", trade(world, o));   // 2.1
        view.put("atPause", pause);   // money can move and the style can change now
        view.put("mostOut", pause ? world.owners().mostOut(o.getId()) : 0);
        int year = BrowseViews.currentYear(world), round = BrowseViews.currentRound(world);
        List<Map<String, Object>> teams = new ArrayList<>();
        for(Team t : world.activeTeamsOf(o.getId())){
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.teamLink(world, t.getId()));
            row.put("series", world.series(t.getSeriesId()).getName());
            row.put("seriesId", t.getSeriesId());
            row.put("drivers", world.raceDriversOf(t.getId(), year, round).stream().map(d -> driver(world, d)).toList());
            row.put("reserves", world.reservesOf(t.getId(), year, round).stream().map(d -> driver(world, d)).toList());
            row.put("position", position(world, t));
            row.put("car", DecisionViews.car(world, t));
            row.put("net", world.phase() == World.Phase.OFFSEASON ? world.financesFor(o.getId(), year - 1).flatMap(f -> f.teams().stream().filter(x -> x.teamId() == t.getId()).findFirst())
                .map(x -> x.net()).orElse(null) : null);
            teams.add(row);
        }
        view.put("teams", teams);
        view.put("academy", world.academyMembers(o.getId(), year).stream().map(d -> driver(world, d)).toList());
        return view;
    }

    // 2.1: the teams the player could sell, with what somebody would pay, and those they could buy
    private static Map<String, Object> trade(World world, Organization own){
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("selling", world.activeTeamsOf(own.getId()).stream().map(t -> {
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.teamLink(world, t.getId()));
            row.put("series", world.series(t.getSeriesId()).getName());
            row.put("whyNot", TeamMarket.whyNotSell(world, t).orElse(null));
            row.put("flagChangeable", world.whyNotChangeTeamNationality(t.getId()).isEmpty());   // bought this offseason
            TeamMarket.bidder(world, t).ifPresent(b -> {
                row.put("price", b.price());
                row.put("buyer", b.organizationId() == null ? null : BrowseViews.orgLink(world, b.organizationId()));
            });
            return row;
        }).toList());
        view.put("buying", TeamMarket.asking(world).stream().map(a -> {
            Team t = world.team(a.teamId());
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.teamLink(world, a.teamId()));
            row.put("seriesId", t.getSeriesId());
            row.put("series", world.series(t.getSeriesId()).getName());
            row.put("tier", world.series(t.getSeriesId()).getTier());
            row.put("owner", BrowseViews.orgLink(world, t.getOrganizationId()));
            row.put("position", position(world, t));
            row.put("drivers", world.raceDriversOf(t.getId(), BrowseViews.currentYear(world), BrowseViews.currentRound(world)).stream().map(d -> driver(world, d)).toList());
            row.put("net", world.financesFor(t.getOrganizationId(), world.upcomingYear() - 1).flatMap(f -> f.teams().stream().filter(x -> x.teamId() == t.getId()).findFirst()).map(x -> x.net()).orElse(null));
            row.put("price", a.price());
            row.put("inDebt", a.inDebt());
            row.put("last", a.last());
            row.put("affordable", a.price() <= own.getBalance());
            return row;
        }).toList());
        return view;
    }

    // Where a team stands now, or finished last season
    static Integer position(World world, Team team){
        Optional<Season> season = world.currentSeason();
        if(season.isEmpty() || !season.get().getCalendars().containsKey(team.getSeriesId()))
            return null;
        if(season.get().isClosed())
            return season.get().finalStandings(team.getSeriesId()).map(t -> t.teamPosition(team.getId())).filter(p -> p > 0).orElse(null);
        if(world.resultsFor(season.get().getYear(), team.getSeriesId()).isEmpty())
            return null;
        return world.liveTeamStandings(team.getSeriesId()).stream().filter(s -> s.id() == team.getId()).map(RankedStanding::position).findFirst().orElse(null);
    }

    static Map<String, Object> driver(World world, long id){
        Map<String, Object> row = new LinkedHashMap<>(BrowseViews.driverLink(world, id));
        row.put("age", world.driver(id).ageAtThisTime(BrowseViews.currentYear(world)));
        row.put("stars", stars(world, world.driver(id)));
        return row;
    }

    // 1 to 10 are red half-stars and 11 to 20 gold ones; null for retired drivers and commissioners
    static Map<String, Object> stars(World world, Driver driver){
        if(world.player().isEmpty() || driver.getStatus() == DriverStatus.RETIRED)
            return null;
        PlayerEngine.Scouting s = PlayerEngine.scout(world, driver);
        return Map.of("now", s.now(), "potential", s.potential(), "own", s.own());
    }

    static Map<String, Object> withStars(World world, long driverId){
        Map<String, Object> row = new LinkedHashMap<>(BrowseViews.driverLink(world, driverId));
        row.put("stars", stars(world, world.driver(driverId)));
        return row;
    }

    static List<Map<String, Object>> styles(){
        io.rollingstart.AcademyRules academy = io.rollingstart.Rules.defaults().academy();
        List<Map<String, Object>> rows = new ArrayList<>();
        for(ManagementStyle s : ManagementStyle.values())
            rows.add(Map.of("code", s.name(), "name", s.getDisplayName(), "spends", Math.round(100 * io.rollingstart.Rules.defaults().finance().payShare(s)), "academy", academy.offers(s), "topTargets", s.canExceedForPriority()));
        return rows;
    }
}
