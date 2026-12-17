package io.rollingstart.server;

import io.rollingstart.ContractType;
import io.rollingstart.Development;
import io.rollingstart.DevelopmentArea;
import io.rollingstart.DevelopmentBook;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverMarket;
import io.rollingstart.Engineer;
import io.rollingstart.Organization;
import io.rollingstart.Replacements;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.Team;
import io.rollingstart.World;
import io.rollingstart.engine.AcademyEngine;
import io.rollingstart.engine.DevelopmentEngine;
import io.rollingstart.engine.EngineerEngine;
import io.rollingstart.engine.FinanceEngine;
import io.rollingstart.engine.MarketEngine;
import io.rollingstart.engine.MarketRounds;
import io.rollingstart.engine.OfferEngine;
import io.rollingstart.engine.PlayerEngine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 2.0, Organization mode: what the player sees when they decide something themselves
final class DecisionViews {
    private DecisionViews(){}
    private static final int SHOWN = 100;

    static Organization own(World world){
        return world.playerOrganization().orElseThrow(() -> new IllegalStateException("You don't own an organization"));
    }

    // Everyone who drives for the organization, their deal and what they could be offered for next season
    static Map<String, Object> contracts(World world){
        Organization own = own(world);
        int now = world.currentSeason().orElseThrow(() -> new IllegalStateException("The first season hasn't started")).getYear();
        boolean yours = world.playerRuns(StaffArea.CONTRACTS, own.getId());
        boolean open = yours && (world.phase() == World.Phase.IN_SEASON || world.offseasonStep() == 7);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("yours", yours);
        view.put("next", now + 1);
        view.put("budget", world.budgetNextSeason(own.getId()));
        Set<Long> everyone = new LinkedHashSet<>();
        for(Team t : world.activeTeamsOf(own.getId()))
            for(SeatContract c : world.contractsOfTeam(t.getId()))
                if(c.getType() != ContractType.ENDURANCE && world.currentDeal(c.getDriverId(), own.getId()).filter(d -> d.getId() == c.getId()).isPresent())
                    everyone.add(c.getDriverId());
        everyone.addAll(world.academyMembers(own.getId(), now));
        List<Map<String, Object>> rows = new ArrayList<>();
        for(long id : everyone){
            if(world.driver(id).getStatus() == io.rollingstart.DriverStatus.RETIRED)
                continue;
            Map<String, Object> row = PlayerViews.driver(world, id);
            Optional<SeatContract> deal = world.currentDeal(id, own.getId());
            row.put("team", deal.map(c -> BrowseViews.teamLink(world, c.getTeamId())).orElse(null));
            row.put("role", deal.map(c -> c.getType().getDisplayName()).orElse("Academy"));
            row.put("until", deal.map(SeatContract::getEndSeason).orElse(null));
            row.put("salary", deal.map(c -> c.salaryFor(Math.min(now, c.getEndSeason()))).orElse(null));
            Optional<SeatContract> next = world.raceContractOf(id, now + 1, 1).or(() -> world.reserveContractOf(id, now + 1, 1));
            row.put("next", next.map(c -> {
                Map<String, Object> n = new LinkedHashMap<>();
                n.put("team", BrowseViews.teamLink(world, c.getTeamId()));
                n.put("until", c.getEndSeason());
                n.put("role", c.getType().getDisplayName());
                return n;
            }).orElse(null));
            if(open){
                Optional<String> whyNot = OfferEngine.whyNot(world, id, own.getId());
                row.put("whyNot", whyNot.orElse(null));
                if(whyNot.isEmpty()){
                    List<Map<String, Object>> options = new ArrayList<>();
                    for(Team t : OfferEngine.seats(world, id, own.getId()))
                        options.add(option(world, id, t, ContractType.RACE));
                    OfferEngine.reservePlace(world, id, own.getId()).ifPresent(t -> options.add(option(world, id, t, ContractType.RESERVE)));
                    row.put("options", options);
                }
                if(world.offseasonStep() == 7)
                    row.put("release", next.filter(c -> c.hasReleaseClause() && c.getType() == ContractType.RACE && world.underperformed(id, now)).map(SeatContract::getId).orElse(null));
            }
            rows.add(row);
        }
        view.put("drivers", rows);
        return view;
    }

    private static Map<String, Object> option(World world, long driverId, Team team, ContractType type){
        Series series = world.series(team.getSeriesId());
        long ask = OfferEngine.ask(world, driverId, team, type), most = OfferEngine.most(world, driverId, team, type);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("teamId", team.getId());
        row.put("team", team.getName());
        row.put("series", series.getName());
        row.put("type", type.name());
        row.put("ask", ask);
        row.put("least", OfferEngine.minimum(world, team, type));
        row.put("most", most);
        row.put("seasons", type == ContractType.RACE ? world.getRules().career().maxRaceContractSeasons() : 1);
        row.put("mood", mood(world, driverId, team, type, Math.min(ask, most)));
        return row;
    }

    static String engineerMood(World world, long engineerId, long teamId, long salary){
        boolean interested = EngineerEngine.candidates(world, teamId).stream().anyMatch(c -> c.engineer().getId() == engineerId && c.interested());
        return mood(EngineerEngine.refusal(world, engineerId, teamId, interested, salary));
    }

    static String mood(World world, long driverId, Team team, ContractType type, long salary){
        return mood(OfferEngine.refusal(world, driverId, team, type, salary));
    }
    private static String mood(double refusal){
        return refusal < 0.15 ? "Keen" : refusal < 0.35 ? "Likely to sign" : refusal < 0.6 ? "Unsure" : "Unlikely to sign";
    }

    // Each team's next race: who can be left out, and who would stand in, in order
    static List<Map<String, Object>> lineups(World world){
        Organization own = own(world);
        if(world.phase() != World.Phase.IN_SEASON || world.completedRounds() >= world.currentSeason().get().roundCount())
            return List.of();
        int year = world.signingYear(), round = world.signingRound();
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Team t : world.activeTeamsOf(own.getId())){
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.teamLink(world, t.getId()));
            row.put("races", world.currentSeason().get().trackFor(t.getSeriesId(), round).isPresent());
            row.put("drivers", world.raceDriversOf(t.getId(), year, round).stream().map(d -> {
                Map<String, Object> driver = PlayerViews.driver(world, d);
                driver.put("resting", world.requirePlayer().getResting().contains(d));
                driver.put("absent", world.absenceCovering(d, year, round).map(a -> a.getReason().getDisplayName()).orElse(null));
                return driver;
            }).toList());
            List<Long> chosen = world.requirePlayer().getStandIns().getOrDefault(t.getId(), List.of());
            Set<Long> all = new LinkedHashSet<>(world.reservesOf(t.getId(), year, round).stream().filter(d -> world.canStandIn(d, t.getId(), year, round, true)).toList());
            world.academyMembers(own.getId(), year).stream().filter(d -> world.canStandIn(d, t.getId(), year, round, false)).forEach(all::add);
            row.put("standIns", all.stream().sorted(Comparator.comparingInt((Long d) -> chosen.contains(d) ? chosen.indexOf(d) : Integer.MAX_VALUE).thenComparingDouble(d -> -world.driver(d).getRating()))
                .map(d -> PlayerViews.driver(world, d)).toList());
            rows.add(row);
        }
        return rows;
    }

    // Drivers far enough below expectation to be dropped now, and who could take the seat
    static List<Map<String, Object>> drops(World world){
        Organization own = own(world);
        if(world.phase() != World.Phase.IN_SEASON || world.completedRounds() >= world.currentSeason().get().roundCount())
            return List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Team t : world.activeTeamsOf(own.getId()))
            for(SeatContract c : world.contractsOfTeam(t.getId())){
                if(!world.atRiskOfDrop(c.getId()))
                    continue;
                Optional<Replacements> candidates = world.replacementCandidates(t.getId());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("contractId", c.getId());
                row.put("driver", PlayerViews.driver(world, c.getDriverId()));
                row.put("team", BrowseViews.teamLink(world, t.getId()));
                row.put("from", candidates.map(r -> switch(r.source()){
                    case RESERVE -> "your reserve";
                    case ACADEMY -> "your academy";
                    case FREE_AGENT -> "free agents";
                    case LOWER_TIER -> "the series below";
                }).orElse(null));
                row.put("candidates", candidates.map(Replacements::drivers).orElse(List.of()).stream().map(d -> PlayerViews.driver(world, d)).sorted(byStars()).limit(SHOWN).toList());
                rows.add(row);
            }
        return rows;
    }

    static Map<String, Object> academy(World world){
        Organization own = own(world);
        Map<String, Object> view = new LinkedHashMap<>();
        boolean open = world.offseasonStep() == 9 && world.playerRuns(StaffArea.ACADEMY, own.getId());
        view.put("open", open);
        if(!open)
            return view;
        int year = world.upcomingYear();
        long taken = world.academyContracts().stream().filter(a -> a.getOrganizationId() == own.getId() && a.getJoinedSeason() == year).count();
        view.put("places", world.runsAcademy(own.getId()) ? Math.max(0, world.academyPlaces(own.getId()) - taken) : 0);
        view.put("answers", world.requirePlayer().getAcademyAsked().map(asked -> asked.stream().map(d -> {
            Map<String, Object> row = PlayerViews.driver(world, d);
            row.put("academy", world.academyOf(d, year).map(a -> BrowseViews.orgLink(world, a.getOrganizationId())).orElse(null));
            row.put("yours", world.academyOf(d, year).filter(a -> a.getOrganizationId() == own.getId()).isPresent());
            return row;
        }).toList()).orElse(null));
        Map<Long, Double> chances = world.runsAcademy(own.getId()) ? AcademyEngine.chances(world, own.getId(), world.requirePlayer().getAcademyTargets()) : Map.of();
        view.put("members", world.academyMembers(own.getId(), year).stream().map(d -> PlayerViews.driver(world, d)).toList());
        view.put("targets", world.requirePlayer().getAcademyTargets());
        Set<Long> before = new java.util.HashSet<>();
        world.academyContracts().stream().filter(a -> a.getOrganizationId() == own.getId()).forEach(a -> before.add(a.getDriverId()));
        List<Map<String, Object>> rows = new ArrayList<>();
        if(world.runsAcademy(own.getId()))
            for(Driver d : world.drivers())
                if(!before.contains(d.getId()) && AcademyEngine.isEligible(world, d, year) && AcademyEngine.inReach(world, own, d, year)){
                    Map<String, Object> row = PlayerViews.driver(world, d.getId());
                    row.put("team", world.raceContractOf(d.getId(), year, 1).map(c -> BrowseViews.teamLink(world, c.getTeamId())).orElse(null));
                    double chance = chances.getOrDefault(d.getId(), 0.0);
                    row.put("chance", chance >= 0.7 ? "Likely to join" : chance >= 0.3 ? "Unsure" : "Unlikely to join");
                    rows.add(row);
                }
        view.put("eligible", rows.stream().sorted(byStars()).limit(SHOWN).toList());
        view.put("inAll", rows.size());
        return view;
    }

    // The best first, as the scouts see them
    private static Comparator<Map<String, Object>> byStars(){
        return Comparator.comparingInt((Map<String, Object> r) -> -grade(r, "potential")).thenComparingInt(r -> -grade(r, "now")).thenComparing(r -> (Integer) r.get("age"));
    }
    private static int grade(Map<String, Object> row, String which){
        return (Integer) ((Map<?, ?>) row.get("stars")).get(which);
    }

    // The driver market in rounds: the player's seats and offers, who wants their drivers, and who they could sign
    static Map<String, Object> market(World world, DiceRoller dice){
        Organization own = own(world);
        Map<String, Object> view = new LinkedHashMap<>();
        boolean open = world.driverMarket().isPresent() && MarketRounds.playerRuns(world);
        view.put("open", open);
        if(!open)
            return view;
        DriverMarket market = world.driverMarket().get();
        MarketRounds rounds = new MarketRounds(dice);
        int year = world.upcomingYear();
        List<Team> teams = world.activeTeamsOf(own.getId());
        boolean done = MarketRounds.racesDone(world);
        view.put("round", market.round());
        view.put("rounds", world.getRules().transfers().rounds());
        view.put("season", year);
        view.put("filling", MarketRounds.fillingSeats(world));   // 2.1: past the rounds, with seats left
        view.put("past", pastOffers(world));
        view.put("budget", MarketRounds.available(world, own.getId(), -1));
        view.put("events", market.events().stream().map(e -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", e.kind().name());
            row.put("driver", PlayerViews.driver(world, e.driverId()));
            row.put("team", BrowseViews.teamLink(world, e.ownTeamId()));
            row.put("other", e.otherTeamId() == null ? null : seatLink(world, e.otherTeamId()));
            row.put("amount", e.amount());
            return row;
        }).toList());
        view.put("teams", teams.stream().map(t -> {
            Map<String, Object> row = new LinkedHashMap<>(seatLink(world, t.getId()));
            row.put("drivers", world.raceDriversOf(t.getId(), year, 1).stream().map(d -> {
                Map<String, Object> driver = PlayerViews.driver(world, d);
                SeatContract c = world.raceContractOf(d, year, 1).get();
                driver.put("until", c.getEndSeason());
                driver.put("salary", c.salaryFor(year));
                return driver;
            }).toList());
            List<Map<String, Object>> offers = new ArrayList<>();
            Set<Long> again = new java.util.HashSet<>();
            market.pending().stream().filter(b -> b.teamId() == t.getId()).forEach(b -> { again.add(b.driverId()); offers.add(bid(world, b, false)); });
            market.leading().stream().filter(b -> b.teamId() == t.getId() && !again.contains(b.driverId())).forEach(b -> offers.add(bid(world, b, true)));
            row.put("offers", offers);
            row.put("free", MarketRounds.freeSeats(world, t.getId(), -1));
            return row;
        }).toList());
        view.put("approaches", market.approaches().stream().map(a -> {
            long id = a.bid().driverId();
            SeatContract c = world.raceContractOf(id, year, 1).get();
            Team from = world.team(c.getTeamId()), to = world.team(a.bid().teamId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("driver", PlayerViews.driver(world, id));
            row.put("team", BrowseViews.teamLink(world, from.getId()));
            row.put("by", seatLink(world, to.getId()));
            row.put("salary", c.salaryFor(year));
            row.put("buyout", a.bid().buyout());
            row.put("match", a.match());
            row.put("most", MarketRounds.mostToKeep(world, id));
            row.put("mood", a.match() == null ? null : staying(rounds.margin(world, id, from, a.match(), to, a.bid().salary())));
            return row;
        }).toList());
        if(done){
            view.put("reserves", MarketRounds.reservePlaces(world).stream().map(t -> {
                Map<String, Object> row = new LinkedHashMap<>(seatLink(world, t.getId()));
                List<Driver> candidates = MarketEngine.reserveCandidates(world, t);
                row.put("places", world.getRules().career().maxReservesPerTeam() - world.reservesOf(t.getId(), year, 1).size());
                row.put("targets", world.requirePlayer().getReserveTargets().getOrDefault(t.getId(), List.of()).stream().map(d -> PlayerViews.driver(world, d)).toList());
                row.put("candidates", candidates.stream().map(d -> PlayerViews.driver(world, d.getId())).sorted(byStars()).limit(SHOWN).map(d -> {
                    d.put("team", world.raceContractOf((Long) d.get("id"), year, 1).map(c -> BrowseViews.teamLink(world, c.getTeamId())).orElse(null));
                    d.put("salary", MarketEngine.reserveSalary(world, (Long) d.get("id"), t));
                    return d;
                }).toList());
                row.put("inAll", candidates.size());
                return row;
            }).toList());
            return view;
        }
        Map<Long, DriverMarket.Bid> leaders = new java.util.HashMap<>();
        market.leading().forEach(b -> leaders.put(b.driverId(), b));
        Set<Long> mine = new java.util.HashSet<>();
        for(DriverMarket.Bid b : market.pending())
            mine.add(b.driverId());
        List<Team> hiring = teams.stream().filter(t -> MarketRounds.freeSeats(world, t.getId(), -1) > 0).toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        if(!hiring.isEmpty())
            for(Driver d : world.drivers()){
                if(d.getStatus() == io.rollingstart.DriverStatus.RETIRED || mine.contains(d.getId()))
                    continue;
                DriverMarket.Bid leader = leaders.get(d.getId());
                if(leader != null && world.isPlayers(world.team(leader.teamId()).getOrganizationId()))
                    continue;
                Optional<SeatContract> current = world.raceContractOf(d.getId(), year, 1);
                long buyout = current.map(c -> world.buyout(c, own.getId())).orElse(0L);
                List<Map<String, Object>> options = new ArrayList<>();
                for(Team t : hiring){
                    if(!rounds.couldSign(world, d.getId(), t))
                        continue;
                    long ask = FinanceEngine.salaryAsk(world, d.getId(), t.getId()), least = world.minimumSalary(t.getId()), most = MarketRounds.available(world, own.getId(), d.getId()) - buyout;
                    if(buyout > 0 && most < least)
                        continue;   // out of reach
                    Map<String, Object> option = new LinkedHashMap<>();
                    option.put("teamId", t.getId());
                    option.put("team", t.getName());
                    option.put("series", world.series(t.getSeriesId()).getName());
                    option.put("ask", ask);
                    option.put("least", least);
                    option.put("most", Math.max(least, most));
                    option.put("mood", bidMood(world, rounds, d.getId(), t, Math.max(least, Math.min(ask, most))));
                    options.add(option);
                }
                if(options.isEmpty() || (current.isPresent() && options.stream().allMatch(o -> o.get("mood").equals(THEIRS))))
                    continue;   // happy where they are
                Map<String, Object> row = PlayerViews.driver(world, d.getId());
                row.put("with", current.map(c -> seatLink(world, c.getTeamId())).orElse(null));
                row.put("until", current.map(SeatContract::getEndSeason).orElse(null));
                row.put("buyout", buyout);
                row.put("leader", leader == null ? null : seatLink(world, leader.teamId()));
                row.put("last", world.lastOffer(d.getId()).filter(o -> o.result() != io.rollingstart.PastOffer.Result.STAFF)
                    .map(o -> Map.of("teamId", o.teamId(), "salary", o.salary(), "seasons", o.seasons())).orElse(null));   // 2.1
                row.put("options", options);
                rows.add(row);
            }
        view.put("seasons", world.getRules().career().maxRaceContractSeasons());
        view.put("candidates", rows.stream().sorted(Comparator.comparingInt((Map<String, Object> r) -> ((List<?>) r.get("options")).stream().allMatch(o -> ((Map<?, ?>) o).get("mood").equals(THEIRS)) ? 1 : 0).thenComparing(byStars())).limit(2 * SHOWN).toList());
        view.put("inAll", rows.size());
        return view;
    }
    private static final String THEIRS = "Prefers the other seat";

    // How an offer compares with the driver's seat or the best offer they have
    static String bidMood(World world, MarketRounds rounds, long driverId, Team team, long salary){
        Optional<SeatContract> current = world.raceContractOf(driverId, world.upcomingYear(), 1);
        Optional<DriverMarket.Bid> leader = world.driverMarket().get().leading().stream().filter(b -> b.driverId() == driverId && !world.isPlayers(world.team(b.teamId()).getOrganizationId())).findFirst();
        if(current.isEmpty() && leader.isEmpty())
            return "No other offer yet";
        double margin = current.isPresent() ? rounds.margin(world, driverId, team, salary, world.team(current.get().getTeamId()), current.get().salaryFor(world.upcomingYear()))
            : rounds.margin(world, driverId, team, salary, world.team(leader.get().teamId()), leader.get().salary());
        return margin > 0.05 ? "Prefers yours" : margin > -0.05 ? "Could go either way" : THEIRS;
    }
    private static String staying(double margin){
        return margin > 0.05 ? "Likely to stay" : margin > -0.05 ? "Could go either way" : "Likely to leave";
    }
    static String matchMood(World world, MarketRounds rounds, long driverId, long salary){
        DriverMarket.Bid bid = world.driverMarket().flatMap(m -> m.approaches().stream().map(DriverMarket.Approach::bid).filter(b -> b.driverId() == driverId).findFirst())
            .orElseThrow(() -> new IllegalArgumentException("Nobody has made them an offer"));
        return staying(rounds.margin(world, driverId, world.team(world.raceContractOf(driverId, world.upcomingYear(), 1).get().getTeamId()), salary, world.team(bid.teamId()), bid.salary()));
    }
    // 2.1: the player's offers in the driver markets, latest first
    static List<Map<String, Object>> pastOffers(World world){
        List<Map<String, Object>> rows = new ArrayList<>();
        for(io.rollingstart.PastOffer o : world.getPastOffers()){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("season", o.season());
            row.put("round", o.round() > world.getRules().transfers().rounds() ? null : o.round());
            row.put("driver", BrowseViews.driverLink(world, o.driverId()));
            row.put("team", seatLink(world, o.teamId()));
            row.put("salary", o.salary());
            row.put("seasons", o.seasons());
            row.put("buyout", o.buyout());
            row.put("result", o.result().name());
            row.put("other", o.otherTeamId() == null ? null : seatLink(world, o.otherTeamId()));
            rows.add(0, row);
        }
        return rows;
    }
    private static Map<String, Object> bid(World world, DriverMarket.Bid b, boolean leading){
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("driver", PlayerViews.driver(world, b.driverId()));
        row.put("salary", b.salary());
        row.put("seasons", b.seasons());
        row.put("buyout", b.buyout());
        row.put("leading", leading);
        return row;
    }
    private static Map<String, Object> seatLink(World world, long teamId){
        Map<String, Object> row = new LinkedHashMap<>(BrowseViews.teamLink(world, teamId));
        Series series = world.series(world.team(teamId).getSeriesId());
        row.put("series", series.getName());
        row.put("tier", series.getTier());
        return row;
    }

    // What each of an own team's parts is like and whether it's better than a season ago, for the season offers are for
    static List<Map<String, Object>> car(World world, Team team){
        int year = world.phase() == World.Phase.IN_SEASON ? world.currentSeason().get().getYear() : world.upcomingYear();
        DevelopmentBook.Car now = world.development().now(team, year);
        Optional<DevelopmentBook.Car> before = world.development().car(team.getId(), year - 1);
        List<DevelopmentArea> areas = new ArrayList<>(DevelopmentEngine.areas(world.series(team.getSeriesId())));
        if(now.powertrainId() != null && world.powertrain(now.powertrainId()).getOrganizationId().filter(o -> o == team.getOrganizationId()).isPresent())
            areas.add(DevelopmentArea.POWERTRAIN);
        return areas.stream().map(a -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", a.name());
            row.put("name", a.getDisplayName());
            row.put("stars", PlayerEngine.grade(level(now, a), a == DevelopmentArea.POWERTRAIN ? now.powertrainId() : team.getId(), a, year));
            Double was = before.filter(b -> a != DevelopmentArea.POWERTRAIN || java.util.Objects.equals(b.powertrainId(), now.powertrainId())).map(b -> level(b, a)).orElse(null);
            row.put("change", was == null ? null : level(now, a) > was + SAME ? "better" : level(now, a) < was - SAME ? "worse" : "same");
            return row;
        }).toList();
    }
    private static final double SAME = 0.05;
    private static double level(DevelopmentBook.Car car, DevelopmentArea area){
        return switch(area){
            case AERODYNAMICS -> car.aerodynamics();
            case CHASSIS -> car.chassis();
            case RELIABILITY -> car.reliability();
            case PIT_CREW -> car.pitCrew();
            case FACILITIES -> car.facilities();
            case POWERTRAIN -> car.powertrain();
        };
    }

    // Before the season: what to spend on, then how it went
    static Map<String, Object> spending(World world){
        Organization own = own(world);
        Map<String, Object> view = new LinkedHashMap<>();
        boolean open = world.offseasonStep() == 12 && world.playerRuns(StaffArea.SPENDING, own.getId());
        view.put("open", open);
        if(!open)
            return view;
        int year = world.upcomingYear();
        List<Development> results = world.development().developments().stream().filter(d -> d.season() == year).toList();
        view.put("done", world.development().isDone());
        view.put("season", year);
        view.put("budget", DevelopmentEngine.available(world, own.getId()));
        view.put("salaries", world.committedSalaries(own.getId()));
        view.put("spent", world.development().spentBy(own.getId(), year));
        List<Team> teams = world.activeTeamsOf(own.getId());
        view.put("teams", teams.stream().map(t -> {
            Map<String, Object> row = new LinkedHashMap<>(seatLink(world, t.getId()));
            row.put("spec", world.series(t.getSeriesId()).isSpec());
            row.put("scale", Math.round(world.getRules().spending().scale() * world.debtThreshold(t.getId())));
            row.put("areas", car(world, t).stream().filter(a -> !a.get("code").equals(DevelopmentArea.POWERTRAIN.name())).map(a -> withResult(a, results.stream()
                .filter(d -> d.teamId() != null && d.teamId() == t.getId() && d.area().name().equals(a.get("code"))).findFirst())).toList());
            return row;
        }).toList());
        List<Map<String, Object>> powertrains = new ArrayList<>();
        for(Series s : world.allSeries()){
            Optional<Team> team = teams.stream().filter(t -> t.getSeriesId() == s.getId()).findFirst();
            if(s.isSpec() || team.isEmpty())
                continue;
            long threshold = world.debtThreshold(team.get().getId());
            io.rollingstart.CarRules rules = world.getRules().car();
            io.rollingstart.Powertrain built = DevelopmentEngine.builtBy(world, s.getId(), own.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("seriesId", s.getId());
            row.put("series", s.getName());
            row.put("scale", Math.round(world.getRules().spending().scale() * threshold));
            row.put("price", Math.round(threshold * rules.powertrainPrice()));
            row.put("cost", Math.round(threshold * rules.powertrainCost()));
            row.put("payment", Math.round(threshold * rules.makerPayment()));
            row.put("own", built == null ? null : withResult(car(world, team.get()).stream().filter(a -> a.get("code").equals(DevelopmentArea.POWERTRAIN.name())).findFirst().get(),
                results.stream().filter(d -> d.powertrainId() != null && d.powertrainId() == built.getId()).findFirst()));
            row.put("customers", built == null ? List.of() : racing(world, built.getId()).stream().filter(t -> t.getOrganizationId() != own.getId()).map(t -> BrowseViews.teamLink(world, t.getId())).toList());
            row.put("supplierId", built != null ? null : team.get().getPowertrainId().orElse(null));
            row.put("suppliers", io.rollingstart.engine.PowertrainEngine.suppliersFor(world, s, own.getId()).stream().map(p -> {
                Map<String, Object> supplier = new LinkedHashMap<>();
                supplier.put("id", p.getId());
                supplier.put("name", p.getOrganizationId().map(o -> world.organization(o).getName()).orElse("Independent supplier"));
                supplier.put("teams", racing(world, p.getId()).stream().map(t -> {
                    Map<String, Object> user = new LinkedHashMap<>(BrowseViews.teamLink(world, t.getId()));
                    user.put("position", PlayerViews.position(world, t));
                    return user;
                }).toList());
                return supplier;
            }).toList());
            powertrains.add(row);
        }
        view.put("powertrains", powertrains);
        return view;
    }
    private static List<Team> racing(World world, long powertrainId){
        return world.activeTeamsIn(world.powertrain(powertrainId).getSeriesId()).stream().filter(t -> t.getPowertrainId().filter(id -> id == powertrainId).isPresent()).toList();
    }
    private static Map<String, Object> withResult(Map<String, Object> area, Optional<Development> result){
        Map<String, Object> row = new LinkedHashMap<>(area);
        row.put("amount", result.map(Development::amount).orElse(0L));
        row.put("result", result.map(d -> d.result().name()).orElse(null));
        return row;
    }

    static Map<String, Object> engineers(World world){
        Organization own = own(world);
        Map<String, Object> view = new LinkedHashMap<>();
        boolean open = world.offseasonStep() == 11 && world.playerRuns(StaffArea.ENGINEERS, own.getId());
        view.put("open", open);
        if(!open)
            return view;
        int year = world.upcomingYear();
        view.put("longest", world.getRules().engineers().maxContract());
        view.put("budget", DevelopmentEngine.available(world, own.getId()));
        view.put("teams", world.activeTeamsOf(own.getId()).stream().map(t -> {
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.teamLink(world, t.getId()));
            List<Engineer> staff = world.engineers().of(t.getId(), year);
            row.put("open", world.series(t.getSeriesId()).getCarsPerTeam() - staff.size());
            row.put("engineers", staff.stream().map(e -> {
                Map<String, Object> r = engineer(world, e);
                var contract = world.engineers().contractOf(e.getId(), year).get();
                r.put("until", contract.endSeason());
                r.put("mayGo", contract.startSeason() < year);
                r.put("salary", contract.salary());
                return r;
            }).toList());
            Set<Long> refused = world.requirePlayer().getEngineersRefused();
            // 2.1: everybody on the market, best first, so the page can search them and show the willing
            // ones too (the best 40 were usually all holding out for better teams)
            long least = EngineerEngine.least(world, t.getId());
            row.put("candidates", EngineerEngine.candidates(world, t.getId()).stream().filter(c -> !refused.contains(c.engineer().getId())).map(c -> {
                Map<String, Object> r = engineer(world, c.engineer());
                long ask = world.engineers().ask(c.engineer().getId(), t.getId());
                r.put("ask", ask);
                r.put("least", least);
                r.put("most", EngineerEngine.most(world, c.engineer().getId(), t.getId()));
                r.put("willing", c.interested());
                r.put("mood", mood(EngineerEngine.refusal(world, c.engineer().getId(), t.getId(), c.interested(), ask)));
                return r;
            }).toList());
            return row;
        }).toList());
        return view;
    }
    private static Map<String, Object> engineer(World world, Engineer e){
        Map<String, Object> row = new LinkedHashMap<>(EngineerViews.link(e));
        row.put("age", e.ageIn(world.upcomingYear()));
        row.put("stars", PlayerEngine.grade(e));
        row.put("with", world.engineers().seatOf(e.getId(), world.upcomingYear() - 1).filter(s -> s.driverId() != null).map(s -> BrowseViews.driverLink(world, s.driverId())).orElse(null));
        return row;
    }
}
