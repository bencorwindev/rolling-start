package io.rollingstart.engine;

import io.rollingstart.ContractEndReason;
import io.rollingstart.ContractType;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.ManagementStyle;
import io.rollingstart.MarketRules;
import io.rollingstart.Organization;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.TrackAdjustments;
import io.rollingstart.TrackType;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

// Offseason steps 10 (race seats) and 11 (reserves), by deferred acceptance: teams
// offer to the candidates they value most, each driver holds the best offer and
// turns down the rest, and turned-down teams offer to their next choice.
//
// Race market pool: free agents and rookies; drivers in seats below tier 1 (moving
// up a tier, by tier number across pyramids); drivers with a season at their team
// and half or less of their contract left (moving sideways). A contracted driver
// only takes a seat they value above their current one. A driver who moves opens
// their old seat, so the market runs in passes until no seat is open. Teams never
// stop offering and free agents always hold an offer; with rookies sized in step 8
// to outnumber the open seats, every seat is filled.
//
// Random valuation factors are rolled once per team-driver pair, the first time
// they're needed.
public final class MarketEngine {
    private static final int MAX_PASSES = 1000;

    private final DiceRoller dice;
    private final FinanceEngine finance;
    private final Map<String, Double> teamNoise = new HashMap<>();
    private final Map<String, Double> driverNoise = new HashMap<>();

    public MarketEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.finance = new FinanceEngine(dice);
    }

    // ---------------------------------------------------------------- race market (step 10)

    // Step 10, or during setup to fill a new career's grids from the starting field
    public List<SeatContract> raceMarket(World world){
        requireSetupOrStep(world, 10);
        List<SeatContract> signed = new ArrayList<>();
        for(int pass = 0; pass < MAX_PASSES; pass++){
            List<Team> open = world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE && world.openRaceSeats(t.getId()) > 0).toList();
            if(open.isEmpty())
                return List.copyOf(signed);
            Map<Long, Long> holds = match(world, open, raceCandidates(world));
            if(holds.isEmpty())
                throw new IllegalStateException("The market could not fill " + open.size() + " teams' open seats");
            for(Map.Entry<Long, Long> hold : holds.entrySet())
                signed.add(signRace(world, hold.getKey(), hold.getValue()));
        }
        throw new IllegalStateException("The market did not settle");
    }

    // A candidate and the tiers they may move to (null = anywhere, for free agents)
    private record Candidate(long driverId, Optional<SeatContract> current){}

    private List<Candidate> raceCandidates(World world){
        int year = world.upcomingYear();
        List<Candidate> candidates = new ArrayList<>();
        for(Driver driver : world.drivers()){
            if(driver.getStatus() == DriverStatus.RETIRED)
                continue;
            Optional<SeatContract> current = world.raceContractOf(driver.getId(), year, 1);
            if(current.isEmpty())
                candidates.add(new Candidate(driver.getId(), Optional.empty()));
            else{
                Team team = world.team(current.get().getTeamId());
                if(!world.series(team.getSeriesId()).isTopTier() || world.canMoveSideways(current.get()))
                    candidates.add(new Candidate(driver.getId(), current));
            }
        }
        return candidates;
    }

    // Whether a candidate may sign with a team at all (eligibility and move rules)
    private boolean mayJoin(World world, Candidate candidate, Team team){
        if(world.isBarred(candidate.driverId(), team.getSeriesId()) || !injuryAllows(world, candidate.driverId(), team))
            return false;
        if(!world.mayRaceIn(candidate.driverId(), team.getSeriesId()))
            return false;   // no dropping down a pyramid after racing higher
        if(!world.reserveDealsAllow(candidate.driverId(), team.getId(), world.upcomingYear(), 1))
            return false;
        if(candidate.current().isEmpty())
            return true;
        SeatContract current = candidate.current().get();
        if(current.getTeamId() == team.getId())
            return false;
        int oldTier = world.series(world.team(current.getTeamId()).getSeriesId()).getTier();
        int newTier = world.series(team.getSeriesId()).getTier();
        return newTier < oldTier || (newTier == oldTier && world.canMoveSideways(current));
    }

    private static boolean injuryAllows(World world, long driverId, Team team){
        int year = world.upcomingYear();
        List<Long> calendar = world.upcomingCalendars().map(c -> c.get(team.getSeriesId())).orElse(List.of());
        int missed = 0;
        for(int round = 1; round <= calendar.size(); round++)
            if(world.absenceCovering(driverId, year, round).filter(a -> a.getReason().isMedical()).isPresent())
                missed++;
        return calendar.isEmpty() || missed <= world.getRules().career().maxInjuredRacesToSign(calendar.size());
    }

    // Team-proposing deferred acceptance; returns driver -> team for the held offers
    private Map<Long, Long> match(World world, List<Team> teams, List<Candidate> pool){
        Map<Long, Candidate> byDriver = new HashMap<>();
        pool.forEach(c -> byDriver.put(c.driverId(), c));
        Map<Long, List<Long>> preferences = new LinkedHashMap<>();
        Map<Long, Integer> seats = new HashMap<>();
        for(Team team : teams){
            seats.put(team.getId(), world.openRaceSeats(team.getId()));
            List<Candidate> eligible = pool.stream().filter(c -> mayJoin(world, c, team)).toList();
            preferences.put(team.getId(), eligible.stream()
                .sorted(Comparator.comparingDouble((Candidate c) -> -teamValue(world, team, c.driverId())).thenComparingLong(Candidate::driverId))
                .map(Candidate::driverId).toList());
        }
        Map<Long, Long> heldBy = new HashMap<>();          // driver -> team
        Map<Long, Double> heldValue = new HashMap<>();     // driver -> value of the held offer
        Map<Long, Long> heldSalary = new HashMap<>();      // driver -> salary offered
        Map<Long, Integer> next = new HashMap<>();
        Map<Long, Long> limits = new HashMap<>();
        for(Team team : teams)
            limits.computeIfAbsent(team.getOrganizationId(), org -> FinanceEngine.spendingLimit(world, org));
        boolean progress = true;
        while(progress){
            progress = false;
            for(Team team : teams){
                long teamId = team.getId();
                List<Long> list = preferences.get(teamId);
                while(heldCount(heldBy, teamId) < seats.get(teamId) && next.getOrDefault(teamId, 0) < list.size()){
                    long driverId = list.get(next.merge(teamId, 1, Integer::sum) - 1);
                    progress = true;
                    long salary = offer(world, team, driverId, list, limits, heldBy, heldSalary, teams);
                    double value = seatValue(world, driverId, team, salary);
                    Candidate candidate = byDriver.get(driverId);
                    if(candidate.current().isPresent()){
                        SeatContract current = candidate.current().get();
                        Team currentTeam = world.team(current.getTeamId());
                        if(value <= seatValue(world, driverId, currentTeam, current.salaryFor(world.upcomingYear())))
                            continue;
                    }
                    Double held = heldValue.get(driverId);
                    if(held != null && held >= value)
                        continue;
                    heldBy.put(driverId, teamId);
                    heldValue.put(driverId, value);
                    heldSalary.put(driverId, salary);
                }
            }
        }
        Map<Long, Long> result = new LinkedHashMap<>();
        heldBy.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> result.put(e.getKey(), e.getValue()));
        offers.clear();
        offers.putAll(heldSalary);
        return result;
    }

    private final Map<Long, Long> offers = new HashMap<>();

    private static int heldCount(Map<Long, Long> heldBy, long teamId){
        int count = 0;
        for(long team : heldBy.values())
            if(team == teamId)
                count++;
        return count;
    }

    // The driver's ask if the organization's remaining spending allows it, keeping the
    // minimum for its other open seats; never below the minimum. A priority target
    // gets the full ask from a style allowed to exceed its limit.
    private long offer(World world, Team team, long driverId, List<Long> preferences, Map<Long, Long> limits,
                       Map<Long, Long> heldBy, Map<Long, Long> heldSalary, List<Team> teams){
        long ask = FinanceEngine.salaryAsk(world, driverId, team.getId());
        long minimum = world.minimumSalary(team.getId());
        Organization organization = world.organization(team.getOrganizationId());
        if(organization.getManagementStyle().canExceedForPriority() && isPriorityTarget(world, team, driverId, preferences))
            return Math.max(minimum, ask);
        long orgId = organization.getId();
        long held = 0;
        int heldSeats = 0;
        int openSeats = 0;
        for(Team t : teams)
            if(t.getOrganizationId() == orgId)
                openSeats += world.openRaceSeats(t.getId());
        for(Map.Entry<Long, Long> hold : heldBy.entrySet())
            if(world.team(hold.getValue()).getOrganizationId() == orgId && hold.getKey() != driverId){
                held += heldSalary.get(hold.getKey());
                heldSeats++;
            }
        long available = limits.get(orgId) - held - (long) Math.max(0, openSeats - heldSeats - 1) * minimum;
        return Math.max(minimum, Math.min(ask, available));
    }

    // The team's top choice, valued at least the Rules' margin above its second
    private boolean isPriorityTarget(World world, Team team, long driverId, List<Long> preferences){
        if(preferences.isEmpty() || preferences.get(0) != driverId)
            return false;
        if(preferences.size() == 1)
            return true;
        double first = teamValue(world, team, preferences.get(0));
        double second = teamValue(world, team, preferences.get(1));
        return first >= second * (1 + world.getRules().finance().priorityMargin());
    }

    private SeatContract signRace(World world, long driverId, long teamId){
        Team team = world.team(teamId);
        int year = world.upcomingYear();
        world.raceContractOf(driverId, year, 1).ifPresent(current -> world.terminateContract(current.getId(), ContractEndReason.PROMOTED));
        long salary = offers.get(driverId);
        long ask = FinanceEngine.salaryAsk(world, driverId, teamId);
        int seasons = ContractEngine.raceLength(world, world.driver(driverId), year, dice);
        boolean clause = dice.chance(ContractEngine.releaseClauseChance(world, world.driver(driverId), team));
        boolean payDriver = finance.rollPayDriver(world, teamId);
        Optional<SeatContract.Subsidy> subsidy = subsidy(world, driverId, team, salary, ask, seasons);
        return world.addSeatContract(driverId, teamId, ContractType.RACE, year + seasons - 1, salaries(salary, subsidy, seasons), payDriver, clause, subsidy);
    }

    // The driver's pay each season: the team's offer, plus any academy subsidy on top
    // (the salary is the full pay; the subsidy is the part the academy covers)
    static List<Long> salaries(long offer, Optional<SeatContract.Subsidy> subsidy, int seasons){
        List<Long> salaries = new ArrayList<>();
        for(int i = 0; i < seasons; i++)
            salaries.add(offer + subsidy.map(s -> s.amounts().get(0)).orElse(0L));
        return salaries;
    }

    // An academy driver signing with an outside team for less than their ask: their
    // organization pays the gap, unless Extra Stingy or beyond its spending limit
    static Optional<SeatContract.Subsidy> subsidy(World world, long driverId, Team team, long salary, long ask, int seasons){
        if(salary >= ask)
            return Optional.empty();
        var academy = world.academyOf(driverId, world.signingYear());
        if(academy.isEmpty() || academy.get().getOrganizationId() == team.getOrganizationId())
            return Optional.empty();
        Organization payer = world.organization(academy.get().getOrganizationId());
        long gap = ask - salary;
        if(!payer.isActive() || payer.getManagementStyle() == ManagementStyle.EXTRA_STINGY || FinanceEngine.spendingLimit(world, payer.getId()) < gap)
            return Optional.empty();
        List<Long> amounts = new ArrayList<>();
        for(int i = 0; i < seasons; i++)
            amounts.add(gap);
        return Optional.of(new SeatContract.Subsidy(payer.getId(), amounts));
    }

    // ---------------------------------------------------------------- reserve market (step 11)

    // The secondary market (1.2, step 11, after reserves): each shared-car team without an
    // endurance driver may sign one, a driver with a race seat in a series of single-driver
    // cars whose main calendar leaves at least half the team's races free; the team takes
    // the one it values most, for the reserve pay. One season; at most one per driver.
    public List<SeatContract> enduranceMarket(World world){
        if(world.offseasonStep() != 11)
            throw new IllegalStateException("The endurance market runs in offseason step 11");
        int year = world.upcomingYear();
        MarketRules rules = world.getRules().market();
        Map<Long, List<Integer>> weekends = world.upcomingWeekends();
        List<SeatContract> signed = new ArrayList<>();
        List<Team> teams = world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE && world.series(t.getSeriesId()).getDriversPerCar() > 1)
            .sorted(Comparator.comparingInt((Team t) -> world.series(t.getSeriesId()).getTier())
                .thenComparing(Comparator.comparingDouble((Team t) -> world.pyramid(world.series(t.getSeriesId()).getPyramidId()).getPrestige()).reversed())
                .thenComparingLong(Team::getId)).toList();
        for(Team team : teams){
            if(world.enduranceDriverOf(team.getId(), year, 1).isPresent() || !dice.chance(rules.enduranceSeatChance()))
                continue;
            List<Integer> teamWeekends = weekends.getOrDefault(team.getSeriesId(), List.of());
            if(teamWeekends.isEmpty())
                continue;
            long floor = world.getRules().economy().minimumReserveSalary(world.minimumSalary(team.getId()));
            if(FinanceEngine.spendingLimit(world, team.getOrganizationId()) < floor)
                continue;
            Optional<Long> pick = world.drivers().stream()
                .filter(d -> d.getStatus() != DriverStatus.RETIRED)
                .map(Driver::getId)
                .filter(d -> world.contractsOfDriver(d).stream().noneMatch(c -> c.getType() == io.rollingstart.ContractType.ENDURANCE && c.isActiveIn(year, 1)))
                .filter(d -> world.raceContractOf(d, year, 1).map(c -> {
                    Series main = world.series(world.team(c.getTeamId()).getSeriesId());
                    if(main.getDriversPerCar() != 1 || c.getEndSeason() < year)
                        return false;
                    List<Integer> busy = weekends.getOrDefault(main.getId(), List.of());
                    long free = teamWeekends.stream().filter(w -> !busy.contains(w)).count();
                    return free * 2 >= teamWeekends.size();
                }).orElse(false))
                .max(Comparator.comparingDouble((Long d) -> teamValue(world, team, d)).thenComparing(Comparator.reverseOrder()));
            if(pick.isEmpty())
                continue;
            long salary = reserveSalary(world, pick.get(), team);
            signed.add(world.addSeatContract(pick.get(), team.getId(), io.rollingstart.ContractType.ENDURANCE, year, List.of(salary), false, false, Optional.empty()));
        }
        return List.copyOf(signed);
    }

    public List<SeatContract> reserveMarket(World world){
        requireSetupOrStep(world, 11);
        int year = world.upcomingYear();
        MarketRules rules = world.getRules().market();
        int maxReserves = world.getRules().career().maxReservesPerTeam();
        List<Team> teams = world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE && world.series(t.getSeriesId()).isTopTier()
            && world.reservesOf(t.getId(), year, 1).size() < maxReserves).toList();
        Map<Long, List<Long>> preferences = new LinkedHashMap<>();
        Map<Long, Integer> seats = new HashMap<>();
        for(Team team : teams){
            long minimum = world.getRules().economy().minimumReserveSalary(world.minimumSalary(team.getId()));
            if(FinanceEngine.spendingLimit(world, team.getOrganizationId()) < minimum)
                continue;
            seats.put(team.getId(), maxReserves - world.reservesOf(team.getId(), year, 1).size());
            List<Long> ownDrivers = world.raceDriversOf(team.getId(), year, 1);
            preferences.put(team.getId(), world.drivers().stream()
                .filter(d -> d.getStatus() != DriverStatus.RETIRED && !ownDrivers.contains(d.getId()) && world.reserveContractOf(d.getId(), year, 1).isEmpty()
                    && world.raceContractOf(d.getId(), year, 1).map(c -> world.reserveAllowed(team.getId(), c.getTeamId())).orElse(true))
                .sorted(Comparator.comparingDouble((Driver d) -> -reserveValue(world, team, d, rules)).thenComparingLong(Driver::getId))
                .map(Driver::getId).toList());
        }
        Map<Long, Long> heldBy = new HashMap<>();
        Map<Long, Double> heldValue = new HashMap<>();
        Map<Long, Integer> next = new HashMap<>();
        boolean progress = true;
        while(progress){
            progress = false;
            for(long teamId : preferences.keySet()){
                List<Long> list = preferences.get(teamId);
                while(heldCount(heldBy, teamId) < seats.get(teamId) && next.getOrDefault(teamId, 0) < list.size()){
                    long driverId = list.get(next.merge(teamId, 1, Integer::sum) - 1);
                    progress = true;
                    Team team = world.team(teamId);
                    double value = seatValue(world, driverId, team, reserveSalary(world, driverId, team));
                    Double held = heldValue.get(driverId);
                    if(held != null && held >= value)
                        continue;
                    heldBy.put(driverId, teamId);
                    heldValue.put(driverId, value);
                }
            }
        }
        List<SeatContract> signed = new ArrayList<>();
        for(Map.Entry<Long, Long> hold : new java.util.TreeMap<>(heldBy).entrySet()){
            Team team = world.team(hold.getValue());
            long salary = reserveSalary(world, hold.getKey(), team);
            int seasons = world.getRules().career().reserveContractSeasons();
            List<Long> salaries = new ArrayList<>();
            for(int i = 0; i < seasons; i++)
                salaries.add(salary);
            signed.add(world.addSeatContract(hold.getKey(), team.getId(), ContractType.RESERVE, year + seasons - 1, salaries, false, false, Optional.empty()));
        }
        return List.copyOf(signed);
    }

    private static double reserveValue(World world, Team team, Driver driver, MarketRules rules){
        double potential = world.getRules().progression().potential(driver.ageAtThisTime(world.upcomingYear()), driver.isProdigy());
        boolean academy = world.academyOf(driver.getId(), world.upcomingYear()).filter(a -> a.getOrganizationId() == team.getOrganizationId()).isPresent();
        double loyalty = academy ? rules.academyBonus() : inOrganization(world, driver.getId(), team) ? rules.organizationBonus() : 0;
        return driver.getRating() + rules.reservePotentialWeight() * potential + loyalty;
    }

    // Racing or in reserve at another of the team's organization's teams, this season or next
    static boolean inOrganization(World world, long driverId, Team team){
        int year = world.signingYear();
        for(io.rollingstart.SeatContract c : world.contractsOfDriver(driverId)){
            if(c.getTeamId() == team.getId() || world.team(c.getTeamId()).getOrganizationId() != team.getOrganizationId())
                continue;
            int last = c.isTerminated() ? c.getTerminatedSeason() : c.getEndSeason();
            if(c.getStartSeason() <= year && last >= year - 1)
                return true;
        }
        return false;
    }

    // The larger of the reserve minimum or a share of the ask, within what the organization can spend
    public static long reserveSalary(World world, long driverId, Team team){
        long minimum = world.getRules().economy().minimumReserveSalary(world.minimumSalary(team.getId()));
        long wanted = Math.max(minimum, Math.round(FinanceEngine.salaryAsk(world, driverId, team.getId()) * world.getRules().market().reserveAskShare()));
        return Math.max(minimum, Math.min(wanted, FinanceEngine.spendingLimit(world, team.getOrganizationId())));
    }

    // ---------------------------------------------------------------- valuations

    // How much a team wants a driver
    public double teamValue(World world, Team team, long driverId){
        MarketRules rules = world.getRules().market();
        Driver driver = world.driver(driverId);
        List<TrackType> calendar = calendarTypes(world, team.getSeriesId());
        double value = driver.getRating() + (calendar.isEmpty() ? 0 : driver.getTrackAdjustments().calendarWeightedAdjustment(calendar));
        Optional<TrackType> driverBest = bestType(driver.getTrackAdjustments());
        if(driverBest.isPresent() && driverBest.equals(bestType(team.getTrackAdjustments())))
            value += rules.carFitBonus();
        value += rules.potentialWeight() * world.getRules().progression().potential(driver.ageAtThisTime(world.signingYear()), driver.isProdigy());
        if(world.academyOf(driverId, world.signingYear()).filter(a -> a.getOrganizationId() == team.getOrganizationId()).isPresent())
            value += rules.academyBonus();
        else if(inOrganization(world, driverId, team))
            value += rules.organizationBonus();   // smaller than the academy bonus, and not on top of it
        if(world.allSeries().stream().anyMatch(s -> world.isBarred(driverId, s.getId())))
            value += rules.barredChampionBonus();
        String key = team.getId() + ":" + driverId;
        double noise = teamNoise.computeIfAbsent(key, k -> dice.between(rules.teamValuationMin(), rules.teamValuationMax()));
        return value * noise;
    }

    // How much a driver wants a seat at a given salary
    public double seatValue(World world, long driverId, Team team, long salary){
        MarketRules rules = world.getRules().market();
        Driver driver = world.driver(driverId);
        Series series = world.series(team.getSeriesId());
        double value = world.pyramid(series.getPyramidId()).getPrestige() * rules.tierScore(series.getTier());
        List<TrackType> calendar = calendarTypes(world, team.getSeriesId());
        double strength = team.getRating() + (calendar.isEmpty() ? 0 : team.getTrackAdjustments().calendarWeightedAdjustment(calendar));
        value += rules.teamStrengthWeight() * Math.max(0, Math.min(1, (strength - 0.5) / 2.0));
        if(world.academyOf(driverId, world.upcomingYear()).filter(a -> a.getOrganizationId() == team.getOrganizationId()).isPresent())
            value += rules.academyLoyalty();
        else if(inOrganization(world, driverId, team))
            value += rules.organizationLoyalty();
        if(driver.getNationality() == team.getNationality())
            value += rules.homeBonus();
        String key = team.getId() + ":" + driverId;
        value *= driverNoise.computeIfAbsent(key, k -> dice.between(rules.driverValuationMin(), rules.driverValuationMax()));
        long ask = FinanceEngine.salaryAsk(world, driverId, team.getId());
        return value + rules.salaryWeight() * Math.min(1.0, ask == 0 ? 1.0 : (double) salary / ask);
    }

    // The single track type with the largest adjustment, if one stands out
    static Optional<TrackType> bestType(TrackAdjustments adjustments){
        TrackType best = null;
        double bestValue = 0;
        boolean tie = false;
        for(TrackType type : TrackType.values()){
            double value = adjustments.getAdjustment(type);
            if(best == null || value > bestValue){
                best = type;
                bestValue = value;
                tie = false;
            }
            else if(value == bestValue)
                tie = true;
        }
        return tie || bestValue <= 0 ? Optional.empty() : Optional.of(best);
    }

    private static List<TrackType> calendarTypes(World world, long seriesId){
        Map<Long, List<Long>> calendars = world.phase() == World.Phase.IN_SEASON ? world.currentSeason().get().getCalendars()
            : world.upcomingCalendars().orElse(Map.of());
        return calendars.getOrDefault(seriesId, List.of()).stream().map(id -> world.track(id).getTrackType()).toList();
    }

    private static void requireSetupOrStep(World world, int step){
        if(world.phase() != World.Phase.SETUP)
            requireStep(world, step);
    }

    private static void requireStep(World world, int step){
        if(world.offseasonStep() != step)
            throw new IllegalStateException("This runs in offseason step " + step + (world.offseasonStep() > 0 ? "; the offseason is at step " + world.offseasonStep() : ""));
    }
}
