package io.rollingstart.server;

import io.rollingstart.ContractType;
import io.rollingstart.Engineer;
import io.rollingstart.EngineerContract;
import io.rollingstart.EngineerSeat;
import io.rollingstart.Lineup;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Stint;
import io.rollingstart.Team;
import io.rollingstart.TyreSupply;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// 2.0: race engineers and the tyres they chose. How good they are stays hidden, like every rating.
final class EngineerViews {
    private EngineerViews(){}

    static Map<String, Object> link(Engineer e){
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("id", e.getId());
        link.put("name", e.getName());
        link.put("nationality", e.getNationality().name());
        return link;
    }

    // The season a page about now shows: the one being raced or just raced
    private static int latestSeats(World world, int year){
        return world.engineers().seatsIn(year).isEmpty() ? year - 1 : year;
    }

    static List<Map<String, Object>> ofTeam(World world, long teamId, int year){
        List<Map<String, Object>> rows = new ArrayList<>();
        for(EngineerSeat seat : world.engineers().seatsIn(latestSeats(world, year)))
            if(seat.teamId() == teamId){
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("engineer", link(world.engineers().engineer(seat.engineerId())));
                row.put("driver", seat.driverId() == null ? null : BrowseViews.driverLink(world, seat.driverId()));
                rows.add(row);
            }
        return rows;
    }

    // Who runs a driver's car now, if it's known
    static Map<String, Object> ofDriver(World world, long driverId, int year){
        return world.engineers().seatsIn(latestSeats(world, year)).stream().filter(s -> s.driverId() != null && s.driverId() == driverId)
            .findFirst().map(s -> link(world.engineers().engineer(s.engineerId()))).orElse(null);
    }

    // The engineer of an entry's car in a race
    static Optional<Engineer> inRace(World world, RaceResult result, RaceEntry entry){
        int year = result.getSeason();
        if(world.isGuest(entry.driverId(), year, result.getRound()))
            return world.engineers().ofDriver(entry.teamId(), entry.driverId(), year);
        Optional<Lineup> lineup = world.lineupOf(entry.teamId(), year, result.getRound());
        if(lineup.isEmpty())
            return Optional.empty();
        List<Long> seats = lineup.get().drivers();
        List<List<Long>> crews = result.carLeads().stream().filter(e -> e.teamId() == entry.teamId() && seats.contains(e.driverId()))
            .map(e -> result.crewOf(e).stream().map(RaceEntry::driverId).toList())
            .sorted(java.util.Comparator.comparingInt(crew -> crew.stream().mapToInt(seats::indexOf).min().getAsInt())).toList();
        List<Engineer> engineers = world.engineers().forCars(entry.teamId(), year, crews);
        for(int i = 0; i < crews.size(); i++)
            if(crews.get(i).contains(entry.driverId()))
                return Optional.ofNullable(engineers.get(i));
        return Optional.empty();
    }

    // The tyres a car ran, stint by stint; null in a race without pit stops
    static List<Map<String, Object>> stints(RaceEntry entry, TyreSupply tyres){
        if(tyres == null)
            return null;
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Stint s : entry.stints()){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tyre", tyres.types().get(s.tyre()).name());
            row.put("laps", s.laps());
            row.put("stopMillis", s.stopMillis() == 0 ? null : s.stopMillis());
            rows.add(row);
        }
        return rows;
    }

    static Map<String, Object> engineer(World world, long id, int year){
        Engineer e = world.engineers().engineer(id);
        Map<String, Object> view = link(e);
        view.put("nationalityName", e.getNationality().getDisplayName());
        view.put("born", e.getYearOfBirth());
        view.put("age", e.ageIn(e.getLastSeason().orElse(year)));
        view.put("since", e.getFirstSeason());
        view.put("retired", e.getLastSeason().orElse(null));
        view.put("formerDriver", e.getDriverId().map(d -> BrowseViews.driverLink(world, d)).orElse(null));
        Optional<EngineerSeat> now = world.engineers().seatOf(id, latestSeats(world, year));
        view.put("team", e.isActive() && now.isPresent() ? BrowseViews.teamLink(world, now.get().teamId()) : null);
        view.put("driver", e.isActive() && now.isPresent() && now.get().driverId() != null ? BrowseViews.driverLink(world, now.get().driverId()) : null);
        List<Map<String, Object>> seasons = new ArrayList<>();
        int allRaces = 0, allWins = 0, allPodiums = 0;
        for(EngineerSeat seat : world.engineers().seatsOf(id)){
            Team team = world.team(seat.teamId());
            int races = 0, wins = 0, podiums = 0;
            for(RaceResult result : world.resultsFor(seat.season(), team.getSeriesId()))
                for(RaceEntry entry : result.carLeads())
                    if(!result.isSprint() && entry.teamId() == team.getId() && inRace(world, result, entry).filter(x -> x == e).isPresent()){
                        races++;
                        int position = entry.status().isClassified() ? entry.position().orElse(0) : 0;
                        wins += position == 1 ? 1 : 0;
                        podiums += position >= 1 && position <= 3 ? 1 : 0;
                    }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("year", seat.season());
            row.put("series", world.series(team.getSeriesId()).getName(seat.season()));
            row.put("team", BrowseViews.teamLink(world, team.getId(), seat.season()));
            row.put("driver", seat.driverId() == null ? null : BrowseViews.driverLink(world, seat.driverId()));
            row.put("races", races);
            row.put("wins", wins);
            row.put("podiums", podiums);
            seasons.add(row);
            allRaces += races;
            allWins += wins;
            allPodiums += podiums;
        }
        view.put("seasons", seasons);
        view.put("stats", Map.of("races", allRaces, "wins", allWins, "podiums", allPodiums));
        List<Map<String, Object>> contracts = new ArrayList<>();
        for(EngineerContract c : world.engineers().contractsOf(id)){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("team", BrowseViews.teamLink(world, c.teamId(), c.startSeason()));
            row.put("from", c.startSeason());
            row.put("to", c.endSeason());
            row.put("ended", c.ended() == null ? null : switch(c.ended()){
                case DRIVER_LEFT -> "left when their driver did";
                case TEAM_GONE -> "team gone";
                case NO_CAR -> "team cut a car";
                case RETIRED -> "retired";
                case LET_GO -> "let go";
            });
            contracts.add(row);
        }
        view.put("contracts", contracts);
        return view;
    }

    private static boolean frontRunner(World world, long driverId, int year){
        if(year < world.getFirstYear())
            return false;
        return world.allSeries().stream().filter(io.rollingstart.Series::isTopTier).flatMap(s -> world.season(year).finalStandings(s.getId()).stream())
            .mapToInt(t -> t.driverPosition(driverId)).anyMatch(p -> p >= 1 && p <= FRONT_RUNNER);
    }

    record Story(String headline, Optional<Long> driverId, long teamId){}

    private static final int FRONT_RUNNER = 5;   // last season's top five

    // Before a season: winners who come back as engineers, and engineers who followed a top-tier front-runner
    static List<Story> news(World world, int year){
        List<Story> stories = new ArrayList<>();
        for(EngineerSeat seat : world.engineers().seatsIn(year)){
            Engineer e = world.engineers().engineer(seat.engineerId());
            String team = world.team(seat.teamId()).getName(year);
            if(e.getDriverId().isPresent() && world.engineers().seatsOf(e.getId()).get(0).season() == year){
                long driver = e.getDriverId().get();
                boolean home = world.contractsOfDriver(driver).stream().anyMatch(c -> c.getTeamId() == seat.teamId() && c.getType() == ContractType.RACE);
                if(world.careerStats(driver).wins() > 0)
                    stories.add(new Story("Former driver " + e.getName() + (home ? " returns to " : " joins ") + team + " as a race engineer", Optional.of(driver), seat.teamId()));
            }
            else if(seat.driverId() != null && world.series(world.team(seat.teamId()).getSeriesId()).isTopTier()
                    && frontRunner(world, seat.driverId(), year - 1)
                    && world.engineers().seatOf(e.getId(), year - 1).filter(s -> s.teamId() != seat.teamId() && seat.driverId().equals(s.driverId())).isPresent())
                stories.add(new Story("Race engineer " + e.getName() + " follows " + world.driver(seat.driverId()).getName() + " to " + team, Optional.of(seat.driverId()), seat.teamId()));
        }
        return stories;
    }
}
