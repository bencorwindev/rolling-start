package io.rollingstart.server;

import io.rollingstart.AcademyContract;
import io.rollingstart.CareerStats;
import io.rollingstart.ContractType;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.Organization;
import io.rollingstart.OrganizationFinances;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.Standing;
import io.rollingstart.Team;
import io.rollingstart.TeamFinances;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// Read-only pages: drivers, teams, organizations (with finances) and history.
// Ratings, potential and rolls never appear; everything here is public record.
final class BrowseViews {
    private BrowseViews(){}

    // ---------------------------------------------------------------- drivers

    // filter: all, racing, reserve, academy, free, retired; q matches name or code
    static List<Map<String, Object>> drivers(World world, String filter, String q){
        String search = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        int year = currentYear(world);
        int round = currentRound(world);
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Driver driver : world.drivers()){
            Optional<SeatContract> race = world.raceContractOf(driver.getId(), year, round);
            Optional<SeatContract> reserve = world.reserveContractOf(driver.getId(), year, round);
            Optional<AcademyContract> academy = world.academyOf(driver.getId(), year);
            boolean retired = driver.getStatus() == DriverStatus.RETIRED;
            boolean keep = switch(filter == null ? "all" : filter){
                case "racing" -> race.isPresent();
                case "reserve" -> reserve.isPresent();
                case "academy" -> academy.isPresent();
                case "free" -> !retired && race.isEmpty();
                case "retired" -> retired;
                default -> !retired;
            };
            if(!keep)
                continue;
            if(!search.isEmpty() && !driver.getName().toLowerCase(Locale.ROOT).contains(search) && !driver.getCode().toLowerCase(Locale.ROOT).equals(search))
                continue;
            Map<String, Object> row = driverSummary(world, driver);
            row.put("team", race.map(c -> world.team(c.getTeamId()).getName()).orElse(null));
            row.put("teamId", race.map(SeatContract::getTeamId).orElse(null));
            row.put("series", race.map(c -> world.series(world.team(c.getTeamId()).getSeriesId()).getName()).orElse(null));
            row.put("role", retired ? "Retired" : race.isPresent() ? "Racing" : reserve.isPresent() ? "Reserve" : "Free agent");
            row.put("academy", academy.map(a -> world.organization(a.getOrganizationId()).getName()).orElse(null));
            CareerStats stats = world.careerStats(driver.getId());
            row.put("wins", stats.wins());
            row.put("titles", stats.championships());
            rows.add(row);
        }
        return rows;
    }

    private static Map<String, Object> driverSummary(World world, Driver driver){
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", driver.getId());
        row.put("name", driver.getName());
        row.put("code", driver.getCode());
        row.put("nationality", driver.getNationality().name());
        row.put("nationalityName", driver.getNationality().getDisplayName());
        row.put("gender", driver.getGender().name());
        row.put("age", driver.ageAtThisTime(driver.getStatus() == DriverStatus.RETIRED ? driver.getRetiredSeason() : currentYear(world)));
        row.put("stars", PlayerViews.stars(world, driver));   // 2.0, Organization mode only
        row.put("number", world.personalNumber(driver.getId()).isPresent() ? world.personalNumber(driver.getId()).getAsInt() : null);
        return row;
    }

    static Map<String, Object> driver(World world, long driverId){
        Driver driver = world.driver(driverId);
        Map<String, Object> view = driverSummary(world, driver);
        int year = currentYear(world);
        int round = currentRound(world);
        view.put("born", driver.getYearOfBirth());
        view.put("debut", driver.getDebutSeason());
        view.put("retired", driver.getStatus() == DriverStatus.RETIRED ? driver.getRetiredSeason() : null);
        view.put("raceTeam", world.raceContractOf(driverId, year, round).map(c -> teamLink(world, c.getTeamId())).orElse(null));
        view.put("reserveTeam", world.reserveContractOf(driverId, year, round).map(c -> teamLink(world, c.getTeamId())).orElse(null));
        view.put("enduranceTeam", world.contractsOfDriver(driverId).stream().filter(c -> c.getType() == ContractType.ENDURANCE && c.isActiveIn(year, round))
            .findFirst().map(c -> teamLink(world, c.getTeamId())).orElse(null));
        view.put("academy", world.academyOf(driverId, year).map(a -> orgLink(world, a.getOrganizationId())).orElse(null));
        double hof = io.rollingstart.engine.HallOfFame.pointsOf(world, driverId);
        view.put("hallOfFamePoints", hof);
        view.put("hallOfFameThreshold", world.getRules().hallOfFame().threshold());
        view.put("inducted", driver.getStatus() == DriverStatus.RETIRED && hof >= world.getRules().hallOfFame().threshold());
        CareerStats stats = world.careerStats(driverId);
        Map<String, Object> statView = new LinkedHashMap<>(Map.of("starts", stats.starts(), "wins", stats.wins(), "podiums", stats.podiums(), "poles", stats.poles(),
            "fastestLaps", stats.fastestLaps(), "points", stats.points(), "titles", stats.championships(), "stageWins", stats.stageWins()));
        statView.put("sprintWins", stats.sprintWins());   // 2.1
        statView.put("sprintPodiums", stats.sprintPodiums());
        statView.put("sprintPoles", stats.sprintPoles());
        view.put("stats", statView);

        // One row per season and series raced, with the team(s) raced for
        List<Map<String, Object>> seasons = new ArrayList<>();
        for(Season season : world.seasons())
            for(long seriesId : season.getCalendars().keySet()){
                Set<Long> teams = new LinkedHashSet<>();
                int starts = 0, wins = 0, points = 0;
                for(RaceResult result : world.resultsFor(season.getYear(), seriesId))
                    for(RaceEntry entry : result.getEntries())
                        if(entry.driverId() == driverId){
                            teams.add(entry.teamId());
                            points += entry.points();
                            if(result.isSprint())
                                continue;   // 2.1: a sprint is no race start or win here
                            starts++;
                            if(entry.position().orElse(0) == 1 && entry.status().isClassified())
                                wins++;
                        }
                if(starts == 0)
                    continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("year", season.getYear());
                row.put("series", world.series(seriesId).getName(season.getYear()));
                row.put("seriesId", seriesId);
                row.put("teams", teams.stream().map(t -> teamLink(world, t, season.getYear())).toList());
                row.put("races", starts);
                row.put("wins", wins);
                row.put("points", points);
                Optional<SeriesStandings> table = season.finalStandings(seriesId);
                row.put("position", table.isPresent() && table.get().driverPosition(driverId) > 0 ? table.get().driverPosition(driverId) : null);
                row.put("final", season.isClosed());
                seasons.add(row);
            }
        view.put("seasons", seasons);

        List<Map<String, Object>> contracts = new ArrayList<>();
        for(SeatContract c : world.contractsOfDriver(driverId)){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", c.getType().getDisplayName());
            row.put("team", teamLink(world, c.getTeamId(), c.getStartSeason()));
            row.put("from", c.getStartSeason() + (c.getStartRound() > 1 ? " (round " + c.getStartRound() + ")" : ""));
            row.put("to", c.isTerminated() ? c.getTerminatedSeason() + " (" + c.getEndReason().get().getDisplayName().toLowerCase(Locale.ROOT) + ")" : String.valueOf(c.getEndSeason()));
            row.put("salary", c.getSalaries().get(0));
            row.put("payDriver", c.isPayDriver());
            row.put("releaseClause", c.hasReleaseClause());
            row.put("subsidizedBy", c.getSubsidy().map(s -> world.organization(s.organizationId()).getName(c.getStartSeason())).orElse(null));
            contracts.add(row);
        }
        view.put("contracts", contracts);

        List<Map<String, Object>> academies = new ArrayList<>();
        for(AcademyContract a : world.academyContracts())
            if(a.getDriverId() == driverId)
                academies.add(Map.of("organization", orgLink(world, a.getOrganizationId()), "joined", a.getJoinedSeason(),
                    "left", a.hasExited() ? a.getExitSeason() + " (" + a.getExitReason().get().getDisplayName().toLowerCase(Locale.ROOT) + ")" : "—"));
        view.put("academies", academies);
        view.put("wetRecord", ConditionViews.wetRecord(world, driverId));   // 2.0
        view.put("engineer", driver.getStatus() == DriverStatus.RETIRED ? null : EngineerViews.ofDriver(world, driverId, year));   // 2.0
        view.put("engineerCareer", world.engineers().formerDriver(driverId).map(EngineerViews::link).orElse(null));
        view.put("ownerCareer", world.owners().formerDriver(driverId).map(OwnerViews::link).orElse(null));
        view.put("headToHeads", RivalryViews.headToHeads(world, driverId));
        view.put("rivals", RivalryViews.rivalsOf(world, driverId));
        return view;
    }

    // ---------------------------------------------------------------- teams

    static List<Map<String, Object>> teams(World world){
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Team team : world.teams()){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", team.getId());
            row.put("name", team.getName());
            row.put("nationality", team.getNationality().name());
            row.put("seriesId", team.getSeriesId());
            row.put("series", world.series(team.getSeriesId()).getName());
            row.put("pyramidId", world.series(team.getSeriesId()).getPyramidId());
            row.put("tier", world.series(team.getSeriesId()).getTier());
            row.put("organization", orgLink(world, team.getOrganizationId()));
            row.put("active", team.getStatus() == TeamStatus.ACTIVE);
            row.put("years", team.getFirstSeason() + "–" + (team.getStatus() == TeamStatus.ACTIVE ? "" : team.getFoldedSeason()));
            row.put("shutDown", team.isShutDown());
            rows.add(row);
        }
        return rows;
    }

    static Map<String, Object> team(World world, long teamId){
        Team team = world.team(teamId);
        Series series = world.series(team.getSeriesId());
        int year = currentYear(world);
        int round = currentRound(world);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", team.getId());
        view.put("name", team.getName());
        view.put("nationality", team.getNationality().name());
        view.put("nationalityName", team.getNationality().getDisplayName());
        view.put("series", series.getName());
        view.put("seriesId", series.getId());
        view.put("pyramid", world.pyramid(series.getPyramidId()).getName());
        view.put("tier", series.getTier());
        view.put("organization", orgLink(world, team.getOrganizationId()));
        view.put("formerNames", formerNames(team.getEarlierNames(), team.getFirstSeason()));
        view.put("firstSeason", team.getFirstSeason());
        view.put("folded", team.getStatus() == TeamStatus.ACTIVE ? null : team.getFoldedSeason());
        view.put("shutDown", team.isShutDown());
        view.put("powertrain", team.getStatus() == TeamStatus.ACTIVE ? PowertrainViews.of(world, team) : null);
        view.put("spec", series.isSpec());
        view.put("drivers", world.raceDriversOf(teamId, year, round).stream().map(d -> PlayerViews.withStars(world, d)).toList());
        view.put("engineers", team.getStatus() == TeamStatus.ACTIVE ? EngineerViews.ofTeam(world, teamId, year) : List.of());
        view.put("reserves", world.reservesOf(teamId, year, round).stream().map(d -> PlayerViews.withStars(world, d)).toList());

        List<Map<String, Object>> seasons = new ArrayList<>();
        Set<Long> everyone = new LinkedHashSet<>();
        for(Season season : world.seasons()){
            if(!season.getCalendars().containsKey(series.getId()))
                continue;
            Set<Long> drivers = new LinkedHashSet<>();
            int points = 0, wins = 0;
            for(RaceResult result : world.resultsFor(season.getYear(), series.getId()))
                for(RaceEntry entry : result.getEntries())
                    if(entry.teamId() == teamId){
                        drivers.add(entry.driverId());
                        points += entry.points();
                        if(!result.isSprint() && entry.position().orElse(0) == 1 && entry.status().isClassified())
                            wins++;
                    }
            if(drivers.isEmpty())
                continue;
            everyone.addAll(drivers);
            Optional<SeriesStandings> table = season.finalStandings(series.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("year", season.getYear());
            row.put("name", team.getName(season.getYear()));
            row.put("position", table.isPresent() && table.get().teamPosition(teamId) > 0 ? table.get().teamPosition(teamId) : null);
            row.put("points", points);
            row.put("wins", wins);
            row.put("drivers", drivers.stream().map(d -> driverLink(world, d)).toList());
            row.put("powertrain", PowertrainViews.of(world, team, season));
            row.put("final", season.isClosed());
            seasons.add(row);
        }
        view.put("seasons", seasons);
        view.put("eras", eras(world, team, seasons));   // 2.1
        view.put("allDrivers", everyone.stream().map(d -> driverLink(world, d)).toList());
        return view;
    }

    // 2.1: what the team did under each name and owner it's had; empty with only one of each
    private static List<Map<String, Object>> eras(World world, Team team, List<Map<String, Object>> seasons){
        java.util.TreeSet<Integer> starts = new java.util.TreeSet<>(Set.of(team.getFirstSeason()));
        team.getEarlierNames().forEach(e -> starts.add(e.lastSeason() + 1));
        team.getSales().forEach(s -> starts.add(s.season()));
        team.getEarlierNationalities().forEach(e -> starts.add(e.lastSeason() + 1));
        if(starts.size() < 2)
            return List.of();
        List<Map<String, Object>> eras = new ArrayList<>();
        for(int from : starts){
            Integer next = starts.higher(from), to = next != null ? Integer.valueOf(next - 1) : team.getStatus() == TeamStatus.ACTIVE ? null : Integer.valueOf(team.getFoldedSeason());
            int raced = 0, wins = 0, points = 0, titles = 0, driverTitles = 0;
            Integer best = null;
            for(Map<String, Object> row : seasons){
                int year = (int) row.get("year");
                if(year < from || (to != null && year > to))
                    continue;
                raced++;
                wins += (int) row.get("wins");
                points += (int) row.get("points");
                Optional<SeriesStandings> table = world.season(year).finalStandings(team.getSeriesId());
                if(table.isEmpty())
                    continue;
                Integer place = (Integer) row.get("position");
                if(place != null && (best == null || place < best))
                    best = place;
                if(table.get().teamChampion() == team.getId())
                    titles++;
                Long last = null;   // the team the champion finished the season with
                for(RaceResult result : world.resultsFor(year, team.getSeriesId()))
                    for(RaceEntry entry : result.getEntries())
                        if(entry.driverId() == table.get().driverChampion())
                            last = entry.teamId();
                if(last != null && last == team.getId())
                    driverTitles++;
            }
            Map<String, Object> era = new LinkedHashMap<>();
            era.put("name", team.getName(from));
            era.put("nationality", team.getNationality(from).name());
            era.put("organization", Map.of("id", team.getOrganizationId(from), "name", world.organization(team.getOrganizationId(from)).getName(from)));
            era.put("from", from);
            era.put("to", to);
            era.put("seasons", raced);
            era.put("titles", titles);
            era.put("driverTitles", driverTitles);
            era.put("wins", wins);
            era.put("points", points);
            era.put("best", best);
            era.put("price", team.getSales().stream().filter(s -> s.season() == from).map(io.rollingstart.TeamSale::price).findFirst().orElse(null));
            eras.add(era);
        }
        return eras;
    }

    // ---------------------------------------------------------------- organizations

    static Map<String, Object> organization(World world, long organizationId){
        Organization org = world.organization(organizationId);
        int year = currentYear(world);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", org.getId());
        view.put("name", org.getName());
        view.put("active", org.isActive());
        view.put("formerNames", formerNames(org.getEarlierNames(), org.getFoundedSeason()));
        view.put("founded", org.getFoundedSeason());
        view.put("inactiveSince", org.isActive() ? null : org.getInactiveSeason());
        view.put("style", org.getManagementStyle().getDisplayName());
        view.put("balance", org.getBalance());
        view.put("owner", OwnerViews.ofOrganization(world, organizationId));   // 2.0
        view.put("owners", OwnerViews.history(world, organizationId));
        view.put("debtThreshold", org.isActive() && !world.activeTeamsOf(organizationId).isEmpty() ? world.organizationDebtThreshold(organizationId) : null);
        view.put("teams", world.teamsOf(organizationId).stream().map(t -> {
            Map<String, Object> row = new LinkedHashMap<>(teamLink(world, t.getId()));
            row.put("series", world.series(t.getSeriesId()).getName());
            row.put("active", t.getStatus() == TeamStatus.ACTIVE);
            return row;
        }).toList());
        view.put("soldTeams", world.getTeamSales().stream().filter(s -> s.fromOrganizationId() == organizationId).map(s -> {   // 2.1, as they were called here
            Map<String, Object> row = new LinkedHashMap<>(teamLink(world, s.teamId(), s.season() - 1));
            row.put("series", world.series(world.team(s.teamId()).getSeriesId()).getName());
            row.put("season", s.season());
            row.put("price", s.price());
            row.put("buyer", orgLink(world, s.toOrganizationId()));
            row.put("now", world.team(s.teamId()).getName());
            return row;
        }).toList());
        view.put("powertrains", PowertrainViews.builtBy(world, organizationId));
        view.put("academy", world.academyMembers(organizationId, year).stream().map(d -> driverLink(world, d)).toList());

        List<Map<String, Object>> finances = new ArrayList<>();
        Long previous = null;   // the last closing balance
        Integer cappedAfter = null;
        boolean free = false;   // whether the last season was before running costs (1.3)
        int previousYear = 0;
        for(OrganizationFinances record : world.financesOf(organizationId)){
            if(previous != null && free && record.closingBalance() - record.net() < previous)
                cappedAfter = previousYear;   // money gone between two seasons: only the 1.3 conversion's cap does that
            long fromOwner = world.owners().transferred(organizationId, record.season());   // 2.0: moved after the season settled
            long buyouts = world.getBuyouts().stream().filter(b -> b.season() == record.season() + 1)   // 2.0: likewise, in the driver market
                .mapToLong(b -> (world.team(b.fromTeamId()).getOrganizationId(b.season()) == organizationId ? b.amount() : 0) - (world.team(b.toTeamId()).getOrganizationId(b.season()) == organizationId ? b.amount() : 0)).sum();
            long developed = world.development().spentBy(organizationId, record.season() + 1);   // 2.0: likewise, before the next season
            long traded = world.getTeamSales().stream().filter(s -> s.season() == record.season() + 1)   // 2.1: likewise, for teams
                .mapToLong(s -> (s.fromOrganizationId() == organizationId ? s.price() : 0) - (s.toOrganizationId() == organizationId ? s.price() : 0)).sum();
            previous = record.closingBalance() + fromOwner + buyouts + traded - developed;
            previousYear = record.season();
            free = !record.teams().isEmpty() && record.teams().stream().allMatch(t -> t.runningCosts() == 0);
            Map<String, Object> season = new LinkedHashMap<>();
            season.put("year", record.season());
            List<Map<String, Object>> lines = new ArrayList<>();
            for(TeamFinances t : record.teams()){
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("team", teamLink(world, t.teamId(), record.season()));
                line.put("tierIncome", t.tierIncome());
                line.put("prizeMoney", t.prizeMoney());
                line.put("sponsorship", t.guaranteedSponsorship() + t.payDriverSponsorship() + t.resultsSponsorship() + t.randomSponsorship());
                line.put("salaries", t.salaries());
                line.put("subsidiesReceived", t.subsidiesReceived());
                line.put("runningCosts", t.runningCosts());
                line.put("powertrainCost", t.powertrainCost());
                line.put("engineerSalaries", t.engineerSalaries());
                line.put("income", t.income());
                line.put("net", t.net());
                lines.add(line);
            }
            season.put("teams", lines);
            season.put("subsidiesPaid", record.subsidiesPaid());
            season.put("powertrains", record.powertrains().stream().map(p -> Map.of(
                "series", world.series(world.powertrain(p.powertrainId()).getSeriesId()).getName(record.season()), "seriesPayment", p.seriesPayment(),
                "customers", p.customers(), "sales", p.sales(), "costs", p.costs(), "net", p.net())).toList());
            season.put("net", record.net());
            season.put("closingBalance", record.closingBalance());
            season.put("fromOwner", fromOwner);
            season.put("buyouts", buyouts);
            season.put("traded", traded);
            season.put("developed", developed);
            finances.add(season);
        }
        if(previous != null && free && org.getBalance() < previous)
            cappedAfter = previousYear;
        view.put("cappedAfter", cappedAfter);
        view.put("finances", finances);
        view.put("paysEngineers", world.player().isPresent());
        view.put("startingBalance", startingBalance(world, organizationId));
        return view;
    }

    // The balance before the first settled season: the first closing balance minus that season's net
    private static Long startingBalance(World world, long organizationId){
        List<OrganizationFinances> history = world.financesOf(organizationId);
        if(history.isEmpty())
            return null;
        return history.get(0).closingBalance() - history.get(0).net();
    }

    static List<Map<String, Object>> organizations(World world){
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Organization org : world.organizations()){
            Map<String, Object> row = new LinkedHashMap<>(orgLink(world, org.getId()));
            row.put("active", org.isActive());
            row.put("style", org.getManagementStyle().getDisplayName());
            row.put("balance", org.getBalance());
            row.put("owner", OwnerViews.ofOrganization(world, org.getId()));
            row.put("teams", world.activeTeamsOf(org.getId()).size());
            rows.add(row);
        }
        return rows;
    }

    // ---------------------------------------------------------------- history

    // Every closed season's champions in every series, newest first
    static List<Map<String, Object>> history(World world){
        List<Map<String, Object>> seasons = new ArrayList<>();
        List<Season> all = new ArrayList<>(world.seasons());
        java.util.Collections.reverse(all);
        for(Season season : all){
            if(!season.isClosed())
                continue;
            List<Map<String, Object>> champions = new ArrayList<>();
            for(Series series : world.allSeries()){
                Optional<SeriesStandings> table = season.finalStandings(series.getId());
                if(table.isEmpty())
                    continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("seriesId", series.getId());
                row.put("series", series.getName(season.getYear()));
                row.put("pyramidId", series.getPyramidId());
                row.put("tier", series.getTier());
                row.put("driver", driverLink(world, table.get().driverChampion()));
                row.put("coChampions", table.get().driverChampions().stream().skip(1).map(c -> driverLink(world, c)).toList());
                row.put("driverPoints", table.get().drivers().get(0).points());
                row.put("team", teamLink(world, table.get().teamChampion(), season.getYear()));
                row.put("teamPoints", table.get().teams().get(0).points());
                champions.add(row);
            }
            seasons.add(Map.of("year", season.getYear(), "champions", champions));
        }
        return seasons;
    }

    // A closed season's final tables for one series
    static Map<String, Object> finalTable(World world, long seriesId, int year){
        Season season = world.season(year);
        SeriesStandings table = season.finalStandings(seriesId).orElseThrow(() -> new IllegalArgumentException("No final table for that season"));
        List<Map<String, Object>> drivers = new ArrayList<>();
        int position = 1;
        for(Standing s : table.drivers()){
            Map<String, Object> row = new LinkedHashMap<>(driverLink(world, s.id()));
            row.put("position", position++);
            row.put("points", s.points());
            row.put("number", world.carNumber(s.id(), seriesId, year).map(n -> n.getNumber()).orElse(null));
            drivers.add(row);
        }
        List<Map<String, Object>> teams = new ArrayList<>();
        position = 1;
        for(Standing s : table.teams()){
            Map<String, Object> row = new LinkedHashMap<>(teamLink(world, s.id(), year));
            row.put("position", position++);
            row.put("points", s.points());
            teams.add(row);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("series", world.series(seriesId).getName(year));
        view.put("year", year);
        view.put("drivers", drivers);
        view.put("teams", teams);
        view.put("playoffs", GameServer.playoffInfo(world, year, seriesId, drivers));
        return view;
    }

    // ---------------------------------------------------------------- hall of fame

    static Map<String, Object> hallOfFame(World world){
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("threshold", world.getRules().hallOfFame().threshold());
        view.put("inductees", io.rollingstart.engine.HallOfFame.inductees(world).stream().map(e -> hofRow(world, e)).toList());
        view.put("watchList", io.rollingstart.engine.HallOfFame.watchList(world).stream().map(e -> hofRow(world, e)).toList());
        return view;
    }

    private static Map<String, Object> hofRow(World world, io.rollingstart.engine.HallOfFame.Entry entry){
        Map<String, Object> row = new LinkedHashMap<>(driverLink(world, entry.driverId()));
        CareerStats stats = world.careerStats(entry.driverId());
        row.put("points", entry.points());
        row.put("inducted", entry.inducted() ? entry.inductedSeason() : null);
        row.put("titles", stats.championships());
        row.put("wins", stats.wins());
        row.put("podiums", stats.podiums());
        row.put("poles", stats.poles());
        Driver driver = world.driver(entry.driverId());
        row.put("career", driver.getDebutSeason() + "–" + (driver.getStatus() == DriverStatus.RETIRED ? driver.getRetiredSeason() : ""));
        return row;
    }

    // ---------------------------------------------------------------- links

    static Map<String, Object> driverLink(World world, long driverId){
        Driver d = world.driver(driverId);
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("id", d.getId());
        link.put("name", d.getName());
        link.put("code", d.getCode());
        link.put("nationality", d.getNationality().name());
        return link;
    }

    static Map<String, Object> teamLink(World world, long teamId){
        Team t = world.team(teamId);
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("id", t.getId());
        link.put("name", t.getName());
        link.put("nationality", t.getNationality().name());
        return link;
    }

    // A link showing the name the team used in that season
    static Map<String, Object> teamLink(World world, long teamId, int season){
        Map<String, Object> link = teamLink(world, teamId);
        link.put("name", world.team(teamId).getName(season));
        link.put("nationality", world.team(teamId).getNationality(season).name());   // 2.1
        return link;
    }

    // Earlier names with the seasons each was used, oldest first
    static List<Map<String, Object>> formerNames(List<io.rollingstart.EarlierName> earlier, int firstSeason){
        List<Map<String, Object>> rows = new ArrayList<>();
        int from = firstSeason;
        for(io.rollingstart.EarlierName e : earlier){
            rows.add(Map.of("name", e.name(), "from", from, "to", e.lastSeason()));
            from = e.lastSeason() + 1;
        }
        return rows;
    }

    static Map<String, Object> orgLink(World world, long organizationId){
        Organization o = world.organization(organizationId);
        Map<String, Object> link = new LinkedHashMap<>();
        link.put("id", o.getId());
        link.put("name", o.getName());
        return link;
    }

    // The season the "current" view is about: the one in progress, else the next one
    static int currentYear(World world){
        return world.phase() == World.Phase.IN_SEASON ? world.currentSeason().get().getYear() : world.upcomingYear();
    }

    static int currentRound(World world){
        if(world.phase() != World.Phase.IN_SEASON)
            return 1;
        return Math.min(world.completedRounds() + 1, world.currentSeason().get().roundCount());
    }
}
