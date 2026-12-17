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
// Race market pool: free agents and rookies, and contracted drivers, who may only move
// a step up (World.isStepUp: a higher tier in their pyramid, or a seat of higher prestige
// × tier score; 1.3) and only to a seat they value above their current one; same-tier
// moves wait for the contract to end. A driver who moves opens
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

    private final Long seed;   // 2.0: fixes the random factors instead, for a market run over several rounds
    private long untouched = -1;   // 2.0: the organization whose contracted drivers nobody may take, and which takes nobody's

    public MarketEngine(DiceRoller dice){
        this(dice, null);
    }
    MarketEngine(DiceRoller dice, Long seed){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.finance = new FinanceEngine(dice);
        this.seed = seed;
    }

    private long waiting = -1;     // 2.1: the organization whose seats are left open for now
    private boolean cheap;         // 2.1: minimum pay and the shortest contracts, for seats the player left open

    // A random factor for a team and driver: rolled, or the same every time for a seed
    private double noise(String key, double least, double most){
        if(seed == null)
            return dice.between(least, most);
        long mixed = seed;
        for(int i = 0; i < key.length(); i++)
            mixed = mixed * 1_000_003L + key.charAt(i);
        return least + new java.util.SplittableRandom(mixed).nextDouble() * (most - least);
    }

    // The race market for the seats a market in rounds left open, around the player's own contracts
    List<SeatContract> fillRest(World world, long organizationId){
        untouched = organizationId;
        try{
            return raceMarket(world);
        }
        finally{
            untouched = -1;
        }
    }

    // 2.1: the same for everyone else's seats; the player fills their own
    List<SeatContract> fillOthers(World world, long organizationId){
        waiting = organizationId;
        try{
            return fillRest(world, organizationId);
        }
        finally{
            waiting = -1;
        }
    }
    // 2.1: and the seats the player leaves, by their staff
    List<SeatContract> fillCheaply(World world, long organizationId){
        cheap = true;
        try{
            return fillRest(world, organizationId);
        }
        finally{
            cheap = false;
        }
    }

    // ---------------------------------------------------------------- race market (step 10)

    // Step 10, or during setup to fill a new career's grids from the starting field
    public List<SeatContract> raceMarket(World world){
        requireSetupOrStep(world, 10);
        List<SeatContract> signed = new ArrayList<>();
        for(int pass = 0; pass < MAX_PASSES; pass++){
            List<Team> open = world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE && t.getOrganizationId() != waiting && world.openRaceSeats(t.getId()) > 0).toList();
            if(open.isEmpty())
                return List.copyOf(signed);
            Map<Long, Long> holds = match(world, open, raceCandidates(world));
            if(holds.isEmpty() && moreWomen(world, open))
                continue;   // 2.1
            if(holds.isEmpty())
                throw new IllegalStateException("The market could not fill " + open.size() + " teams' open seats");
            for(Map.Entry<Long, Long> hold : holds.entrySet())
                signed.add(signRace(world, hold.getKey(), hold.getValue()));
        }
        throw new IllegalStateException("The market did not settle");
    }

    // 2.1: the women who arrived went elsewhere, so more come for the seats left in women-only
    // series; false when nobody is missing there. The player's last seats always find someone.
    private boolean moreWomen(World world, List<Team> open){
        int seats = open.stream().filter(t -> cheap || world.series(t.getSeriesId()).isWomenOnly()).mapToInt(t -> world.openRaceSeats(t.getId())).sum();
        RookieGenerator generator = new RookieGenerator(dice, new NameGenerator());
        for(int i = 0; i < seats; i++)
            generator.woman(world);
        return seats > 0;
    }

    // A candidate and the tiers they may move to (null = anywhere, for free agents)
    record Candidate(long driverId, Optional<SeatContract> current){}

    List<Candidate> raceCandidates(World world){
        int year = world.upcomingYear();
        List<Candidate> candidates = new ArrayList<>();
        for(Driver driver : world.drivers()){
            if(driver.getStatus() == DriverStatus.RETIRED)
                continue;
            Optional<SeatContract> current = world.raceContractOf(driver.getId(), year, 1);
            if(current.isEmpty() || hasStepUp(world, current.get()))
                candidates.add(new Candidate(driver.getId(), current));
        }
        return candidates;
    }

    // Whether a candidate may sign with a team at all (eligibility and move rules)
    boolean mayJoin(World world, Candidate candidate, Team team){
        if(untouched >= 0 && candidate.current().isPresent()
                && (team.getOrganizationId() == untouched || world.team(candidate.current().get().getTeamId()).getOrganizationId() == untouched))
            return false;
        if(seed != null && candidate.current().isPresent() && world.contractsOfDriver(candidate.driverId()).stream()
                .anyMatch(c -> c.getEndReason().filter(r -> r == ContractEndReason.PROMOTED).isPresent() && c.getTerminatedSeason() == world.upcomingYear() && c.getTerminatedLastRound() == 0))
            return false;   // in a market in rounds, a driver bought out of one contract isn't bought out of the next as well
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
        return world.isStepUp(world.team(current.getTeamId()).getSeriesId(), team.getSeriesId());
    }

    // Whether any series is a step up from the driver's current seat (the top seat has none)
    private static boolean hasStepUp(World world, SeatContract current){
        long from = world.team(current.getTeamId()).getSeriesId();
        return world.allSeries().stream().anyMatch(s -> world.isStepUp(from, s.getId()));
    }

    // 1.3: the next step on the driver's path: one tier up in the pyramid where their career
    // stands, or, for an academy driver not yet racing in one of their organization's
    // pyramids, that pyramid's entry tier (its lowest), unless it would be a step down
    public static boolean isPathwaySeat(World world, long driverId, Team team){
        Series target = world.series(team.getSeriesId());
        Optional<Series> career = world.careerSeries(driverId);
        if(career.isPresent() && career.get().getPyramidId() == target.getPyramidId())
            return target.getTier() == career.get().getTier() - 1;
        if(!academyPyramid(world, driverId, target) || !notAStepDown(world, career, target))
            return false;
        int lowest = world.allSeries().stream().filter(s -> s.getPyramidId() == target.getPyramidId()).mapToInt(Series::getTier).max().getAsInt();
        return target.getTier() == lowest;
    }

    // Whether the driver is in the academy of an organization with a team in the series' pyramid
    private static boolean academyPyramid(World world, long driverId, Series target){
        return world.academyOf(driverId, world.signingYear()).filter(a -> world.activeTeamsOf(a.getOrganizationId()).stream()
            .anyMatch(t -> world.series(t.getSeriesId()).getPyramidId() == target.getPyramidId())).isPresent();
    }

    // A rookie, or a seat worth at least as much as where the driver's career stands
    private static boolean notAStepDown(World world, Optional<Series> career, Series target){
        return career.isEmpty() || world.seatScore(target) >= world.seatScore(career.get()) - 1e-9;
    }

    // 1.3: a driver from the team's own pyramid: their career stands lower in it, or they're in
    // the academy of an organization with a team in it and the seat isn't a step down for them
    // (feeder teams take the academies' drivers)
    public static boolean fromOwnLadder(World world, long driverId, Team team){
        Series target = world.series(team.getSeriesId());
        Optional<Series> career = world.careerSeries(driverId);
        if(career.filter(s -> s.getPyramidId() == target.getPyramidId() && s.getTier() > target.getTier()).isPresent())
            return true;
        return academyPyramid(world, driverId, target) && notAStepDown(world, career, target);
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
            preferences.put(team.getId(), ranked(world, team, eligible));
        }
        Map<Long, Long> heldBy = new HashMap<>();          // driver -> team
        Map<Long, Double> heldValue = new HashMap<>();     // driver -> value of the held offer
        Map<Long, Long> heldSalary = new HashMap<>();      // driver -> salary offered
        Map<Long, Long> heldCost = new HashMap<>();        // and with the buyout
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
                    Candidate candidate = byDriver.get(driverId);
                    long buyout = candidate.current().map(c -> world.buyout(c, team.getOrganizationId())).orElse(0L);   // 2.0
                    long salary = offer(world, team, driverId, list, limits, heldBy, heldCost, teams, buyout);
                    if(salary < 0)
                        continue;   // can't afford the buyout
                    double value = seatValue(world, driverId, team, salary);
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
                    heldCost.put(driverId, salary + buyout);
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

    // The candidates a team would like, best first
    List<Long> ranked(World world, Team team, List<Candidate> eligible){
        // 1.3.1: each driver's value worked out once, not at every comparison; the noise is still
        // drawn inside the comparison, so the dice are rolled in the same order as before
        Map<Long, Double> base = new HashMap<>();
        for(Candidate c : eligible)
            base.put(c.driverId(), baseTeamValue(world, team, c.driverId()));
        return eligible.stream()
            .sorted(Comparator.comparingDouble((Candidate c) -> -base.get(c.driverId()) * teamNoise(world, team, c.driverId())).thenComparingLong(Candidate::driverId))
            .map(Candidate::driverId).toList();
    }

    private static int heldCount(Map<Long, Long> heldBy, long teamId){
        int count = 0;
        for(long team : heldBy.values())
            if(team == teamId)
                count++;
        return count;
    }

    // The driver's ask if the organization's remaining spending allows it, keeping the
    // minimum for its other open seats; never below the minimum. A priority target
    // gets the full ask from a style allowed to exceed its limit. 2.0: -1 when a buyout
    // comes with it and the organization can't afford both.
    private long offer(World world, Team team, long driverId, List<Long> preferences, Map<Long, Long> limits,
                       Map<Long, Long> heldBy, Map<Long, Long> heldCost, List<Team> teams, long buyout){
        long ask = FinanceEngine.bid(world, driverId, team.getId());
        long minimum = world.minimumSalary(team.getId());
        if(cheap)
            return minimum;
        Organization organization = world.organization(team.getOrganizationId());
        if(buyout == 0 && organization.getManagementStyle().canExceedForPriority() && isPriorityTarget(world, team, driverId, preferences))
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
                held += heldCost.get(hold.getKey());
                heldSeats++;
            }
        long available = limits.get(orgId) - held - (long) Math.max(0, openSeats - heldSeats - 1) * minimum - buyout;
        if(buyout > 0 && available < minimum)
            return -1;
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
        return sign(world, driverId, teamId, offers.get(driverId), cheap ? world.getRules().career().minRaceContractSeasons() : 0);
    }

    // seasons: 0 lets the team's staff choose
    SeatContract sign(World world, long driverId, long teamId, long salary, int length){
        Team team = world.team(teamId);
        int year = world.upcomingYear();
        world.raceContractOf(driverId, year, 1).ifPresent(current -> world.buyOut(current.getId(), teamId));
        long ask = FinanceEngine.salaryAsk(world, driverId, teamId);
        int seasons = length > 0 ? length : firstDeal(world, team, year).orElseGet(() -> ContractEngine.raceLength(world, world.driver(driverId), year, dice));
        boolean clause = dice.chance(ContractEngine.releaseClauseChance(world, world.driver(driverId), team));
        boolean payDriver = finance.rollPayDriver(world, teamId);
        Optional<SeatContract.Subsidy> subsidy = subsidy(world, driverId, team, salary, ask, seasons);
        return world.addSeatContract(driverId, teamId, ContractType.RACE, year + seasons - 1, salaries(salary, subsidy, seasons), payDriver, clause, subsidy);
    }

    // 2.0: a team the player founds signs its first drivers for one season and two in turn, so
    // their contracts don't all end together and the first offers come in its first season
    private static Optional<Integer> firstDeal(World world, Team team, int year){
        return world.isPlayers(team.getOrganizationId()) && team.getFirstSeason() == year ? Optional.of(world.raceDriversOf(team.getId(), year, 1).size() % 2 + 1) : Optional.empty();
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
                .filter(d -> world.openToGender(d, team.getSeriesId()) && world.otherDiscipline(d, team.getSeriesId()).isEmpty())   // 1.3, 2.1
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
            List<Driver> candidates = reserveCandidates(world, team);
            if(world.playerRuns(io.rollingstart.StaffArea.MARKET, team.getOrganizationId())){   // 2.0: only whom they name, in their order
                List<Long> named = world.requirePlayer().getReserveTargets().getOrDefault(team.getId(), List.of());
                preferences.put(team.getId(), named.stream().filter(d -> candidates.contains(world.driver(d))).toList());
                continue;
            }
            Map<Long, Double> values = new HashMap<>();   // 1.3.1: worked out once per driver, not per comparison
            for(Driver d : candidates)
                values.put(d.getId(), reserveValue(world, team, d, rules));
            preferences.put(team.getId(), candidates.stream()
                .sorted(Comparator.comparingDouble((Driver d) -> -values.get(d.getId())).thenComparingLong(Driver::getId))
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

    // Who a team could take as a reserve next season
    public static List<Driver> reserveCandidates(World world, Team team){
        int year = world.upcomingYear();
        List<Long> ownDrivers = world.raceDriversOf(team.getId(), year, 1);
        return world.drivers().stream()
            .filter(d -> d.getStatus() != DriverStatus.RETIRED && !ownDrivers.contains(d.getId()) && world.reserveContractOf(d.getId(), year, 1).isEmpty()
                && world.openToGender(d.getId(), team.getSeriesId()) && world.otherDiscipline(d.getId(), team.getSeriesId()).isEmpty()   // 1.3, 2.1
                && world.raceContractOf(d.getId(), year, 1).map(c -> world.reserveAllowed(team.getId(), c.getTeamId())).orElse(true))
            .toList();
    }

    private static double reserveValue(World world, Team team, Driver driver, MarketRules rules){
        double potential = world.getRules().progression().potential(driver.ageAtThisTime(world.upcomingYear()), driver.isProdigy());
        boolean academy = world.academyOf(driver.getId(), world.upcomingYear()).filter(a -> a.getOrganizationId() == team.getOrganizationId()).isPresent();
        double loyalty = academy ? rules.academyBonus() : inOrganization(world, driver.getId(), team) ? rules.organizationBonus() : 0;
        boolean free = world.raceContractOf(driver.getId(), world.upcomingYear(), 1).isEmpty();
        double pyramid = free || fromOwnLadder(world, driver.getId(), team) ? rules.reservePyramidBonus() : 0;   // 1.3: free agents and the pyramid's own drivers
        return driver.getRating() + rules.reservePotentialWeight() * potential + loyalty + pyramid;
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
        return baseTeamValue(world, team, driverId) * teamNoise(world, team, driverId);
    }

    // The team's view of the driver before its own noise
    private double baseTeamValue(World world, Team team, long driverId){
        MarketRules rules = world.getRules().market();
        Driver driver = world.driver(driverId);
        List<TrackType> calendar = calendarTypes(world, team.getSeriesId());
        double value = driver.getRating() + (calendar.isEmpty() ? 0 : driver.getTrackAdjustments().calendarWeightedAdjustment(calendar));
        Optional<TrackType> driverBest = bestType(driver.getTrackAdjustments());
        if(driverBest.isPresent() && driverBest.equals(carBestType(team.getTrackAdjustments())))
            value += rules.carFitBonus();
        value += rules.potentialWeight() * world.getRules().progression().potential(driver.ageAtThisTime(world.signingYear()), driver.isProdigy());
        if(world.academyOf(driverId, world.signingYear()).filter(a -> a.getOrganizationId() == team.getOrganizationId()).isPresent())
            value += rules.academyBonus();
        else if(inOrganization(world, driverId, team))
            value += rules.organizationBonus();   // smaller than the academy bonus, and not on top of it
        if(world.allSeries().stream().anyMatch(s -> world.isBarred(driverId, s.getId())))
            value += rules.barredChampionBonus();
        if(fromOwnLadder(world, driverId, team))
            value += rules.pyramidScoutBonus();   // teams know their own pyramid's lower tiers
        if(world.series(team.getSeriesId()).getTier() >= rules.youthTierFrom() && driver.ageAtThisTime(world.signingYear()) < rules.youthAgeLimit())
            value += rules.youthBonus();   // the lowest tiers are development series
        return value;
    }

    // The team's noise on its view of the driver, rolled the first time it's needed
    private double teamNoise(World world, Team team, long driverId){
        MarketRules rules = world.getRules().market();
        return teamNoise.computeIfAbsent(team.getId() + ":" + driverId, k -> noise("team" + k, rules.teamValuationMin(), rules.teamValuationMax()));
    }

    // How fast a team's car is on its series' upcoming calendar: a spec series' car is the common car plus the team's share
    public static double carStrength(World world, Team team){
        Series series = world.series(team.getSeriesId());
        if(series.isSpec())
            return new io.rollingstart.TeamRatingSnapshot(team.getRating(), team.getTrackAdjustments()).inSpecSeries(series.getSpecShare().get(), world.getRules().progression().teamCenter()).rating();
        List<TrackType> calendar = calendarTypes(world, team.getSeriesId());
        return team.getRating() + (calendar.isEmpty() ? 0 : team.getTrackAdjustments().calendarWeightedAdjustment(calendar));
    }

    // How much a driver wants a seat at a given salary
    public double seatValue(World world, long driverId, Team team, long salary){
        return seatValue(world, driverId, team, salary, world.getRules().transfers().payCap());   // 2.0: more than the ask counts
    }

    // payCap: how far above the ask more pay still counts
    double seatValue(World world, long driverId, Team team, long salary, double payCap){
        MarketRules rules = world.getRules().market();
        Driver driver = world.driver(driverId);
        Series series = world.series(team.getSeriesId());
        double value = world.pyramid(series.getPyramidId()).getPrestige() * rules.tierScore(series.getTier());
        double strength = carStrength(world, team);
        value += rules.teamStrengthWeight() * Math.max(0, Math.min(1, (strength - 0.5) / 2.0));
        if(world.academyOf(driverId, world.upcomingYear()).filter(a -> a.getOrganizationId() == team.getOrganizationId()).isPresent())
            value += rules.academyLoyalty();
        else if(inOrganization(world, driverId, team))
            value += rules.organizationLoyalty();
        if(driver.getNationality() == team.getNationality())
            value += rules.homeBonus();
        if(isPathwaySeat(world, driverId, team))
            value += rules.pathwayBonus();   // the next step up their own ladder
        String key = team.getId() + ":" + driverId;
        value *= driverNoise.computeIfAbsent(key, k -> noise("driver" + k, rules.driverValuationMin(), rules.driverValuationMax()));
        long ask = FinanceEngine.salaryAsk(world, driverId, team.getId());
        double pay = ask == 0 ? 1.0 : (double) salary / ask;
        return value + rules.salaryWeight() * Math.min(1.0, pay) + world.getRules().transfers().overpaid() * Math.max(0, Math.min(payCap, pay) - 1);
    }

    // 2.0: the track type a car is clearly best at; strengths are to the hundredth, so a slight
    // edge doesn't count (a tenth once rounded, as before)
    static Optional<TrackType> carBestType(TrackAdjustments strengths){
        return bestType(strengths).filter(type -> strengths.getAdjustment(type) >= 0.05);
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
