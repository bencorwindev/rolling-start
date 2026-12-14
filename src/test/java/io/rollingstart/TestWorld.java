package io.rollingstart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

// A small universe for World tests, plus a stand-in race engine that turns rolls
// into valid results.
//
// Basic world (setup phase, first season 2026):
//   pyramid 0 "World" (1.0, 10 laps), scoring 0 "Simple" 10-6-4-3-2-1 with no bonuses,
//   scoring 1 "Bonus" 10-6-4-3-2-1, pole +1, fastest lap +1, cutoff 3,
//   series 0 "Formula" tier 1, 2 cars, 3-5 teams,
//   tracks 0 road (5 km) and 1 oval (4 km),
//   organizations 0-2 (Neutral, $10M), teams 0-2 (ratings 1.5, 1.4, 1.3, one per organization),
//   drivers 0-5 born 2000 with ratings 1.5 down to 1.0.
final class TestWorld {
    static final int YEAR = 2026;
    static final long MIN_SALARY = 200_000;          // tier 1 of a one-tier pyramid, 2 cars
    static final long MIN_RESERVE_SALARY = 100_000;
    static final TrackAdjustments NEUTRAL = new TrackAdjustments(0, 0);
    // 300 km, the DNF reference distance, so race rolls give the plain roll table (60 laps of the road course)
    static final RaceLength TEST_LENGTH = RaceLength.distanceKm(300);

    final World world;
    final Pyramid pyramid;
    final ScoringSystem simple;
    final ScoringSystem bonus;
    final Series formula;
    final Track road;
    final Track oval;
    final List<Organization> orgs = new ArrayList<>();
    final List<Team> teams = new ArrayList<>();
    final List<Driver> drivers = new ArrayList<>();

    TestWorld(){
        this(Rules.defaults(), 1.5, 1.4, 1.3, 1.2, 1.1, 1.0);
    }

    TestWorld(Rules rules){
        this(rules, 1.5, 1.4, 1.3, 1.2, 1.1, 1.0);
    }

    TestWorld(Rules rules, double... driverRatings){
        this(rules, false, driverRatings);
    }

    // As the basic world, but team 1 belongs to organization 0 (as Racing Bulls belongs to
    // Red Bull), so team 0 and team 1 may share reserves within the series; organization 1
    // exists but owns no team
    static TestWorld sharedOrganization(Rules rules){
        return new TestWorld(rules, true, 1.5, 1.4, 1.3, 1.2, 1.1, 1.0);
    }
    static TestWorld sharedOrganization(){
        return sharedOrganization(Rules.defaults());
    }

    // As the basic world, but Formula runs one shared car per team with two drivers: the same
    // two seats per team (drivers 0-1 crew team 0's car, and so on)
    static TestWorld sharedCars(){
        return new TestWorld(Rules.defaults(), false, true, 1.5, 1.4, 1.3, 1.2, 1.1, 1.0);
    }

    private TestWorld(Rules rules, boolean teamOneInOrganizationZero, double... driverRatings){
        this(rules, teamOneInOrganizationZero, false, driverRatings);
    }

    // As the basic world, with a change to the universe made before any driver exists
    // (e.g. a smaller maximum grid), which setup only allows then
    static TestWorld beforeDrivers(Rules rules, java.util.function.Consumer<TestWorld> change){
        pendingChange = change;
        try{
            return new TestWorld(rules, false, false, 1.5, 1.4, 1.3, 1.2, 1.1, 1.0);
        }
        finally{
            pendingChange = null;
        }
    }
    private static java.util.function.Consumer<TestWorld> pendingChange;

    // As the basic world, but scoring races with the rules as given (the default roll base of 100)
    static TestWorld withRulesAsGiven(Rules rules, double... driverRatings){
        keepRules = true;
        try{
            return new TestWorld(rules, false, false, driverRatings.length == 0 ? new double[]{1.5, 1.4, 1.3, 1.2, 1.1, 1.0} : driverRatings);
        }
        finally{
            keepRules = false;
        }
    }
    static boolean keepRules;

    // 1.3.1: test worlds score races the classic way (roll × rating, roll base 0, gap factor 0.05), so the
    // hand-built finishing orders below can put any driver anywhere; the default roll base
    // is tested on its own (RaceSimulatorTest, PaceOverLuckTest)
    // 2.0: and their top series is $500k in size, with the minimum pay of $200k a seat used below
    static EconomyRules classicMoney(EconomyRules e){
        return new EconomyRules(500_000, e.prestigePower(), e.secondTierShare(), e.lowerTierShare(), e.specSize(), e.incomePerExtraCar(), e.lowerSeriesCut(), 1.6, e.championPrizeMultiplier(), e.prizeStepPerPlace(),
            e.guaranteedSponsorship(), e.payDriverSponsorship(), e.maxResultsSponsorship(), e.maxRandomSponsorship(), 0.8, e.reserveSalaryMinShare(), e.runningCostBase(), e.runningCostPerCar(), e.runningCostMaxCars());
    }

    static Rules classicRolls(Rules rules){
        RaceRules r = rules.race();
        TimingRules t = rules.timing();   // and the classic gaps that go with it
        TimingRules classicTiming = new TimingRules(t.ovalSpeedKmh(), t.roadSpeedKmh(), t.streetSpeedKmh(), t.tierSpeedStep(), t.ovalFullSpeedLengthMetres(), t.ovalShortTrackExponent(),
            t.gapFactor() == 0.11 ? 0.05 : t.gapFactor(), t.gapVariation(), t.minIntervalSeconds(), t.maxIntervalSeconds(), t.leaderTimeVariation(), t.classifiedDnfFromShare(),
            t.kartSpeedFactor(), t.motorbikeSpeedFactor());
        return new Rules(new RaceRules(r.dieSides(), r.dnqMaxRoll(), r.gridBonusMaxPercent(), r.raceRolls(), r.dnfReferenceKm(), r.maxDnfRolls(), 0),
            classicTiming, rules.injuries(), rules.progression(), rules.retirement(), rules.generation(), rules.contracts(), rules.finance(), rules.universe(),
            rules.career(), rules.market(), classicMoney(rules.economy()), rules.academy(), rules.midSeason(), rules.carNumbers(), rules.hallOfFame(), rules.car(), rules.pit(), rules.engineers(), rules.events().off(), rules.owners(), rules.offers());
    }

    private TestWorld(Rules rules, boolean teamOneInOrganizationZero, boolean sharedCars, double... driverRatings){
        world = new World(keepRules ? rules : classicRolls(rules), YEAR);
        pyramid = world.addPyramid("World", 1.0);
        simple = world.addScoringSystem("Simple", List.of(10, 6, 4, 3, 2, 1), 0, 0, 0);
        bonus = world.addScoringSystem("Bonus", List.of(10, 6, 4, 3, 2, 1), 1, 1, 3);
        formula = world.addSeries("Formula", pyramid.getID(), 1, 2, 3, 5, simple.getId(), TEST_LENGTH);
        if(sharedCars){
            world.changeCarsPerTeam(formula.getId(), 1);
            world.changeDriversPerCar(formula.getId(), 2);
        }
        road = world.addTrack("Lakeside", Nationality.CAN, TrackType.ROAD, 5000);
        oval = world.addTrack("Speedway", Nationality.USA, TrackType.OVAL, 4000);
        double[] teamRatings = {1.5, 1.4, 1.3};
        for(int i = 0; i < 3; i++){
            orgs.add(world.addOrganization("Org " + i, ManagementStyle.NEUTRAL, 10_000_000));
            long owner = teamOneInOrganizationZero && i == 1 ? orgs.get(0).getId() : orgs.get(i).getId();
            teams.add(world.addStartingTeam("Team " + i, formula.getId(), owner, Nationality.GBR, teamRatings[i], NEUTRAL));
        }
        if(pendingChange != null)
            pendingChange.accept(this);
        for(int i = 0; i < driverRatings.length; i++)
            drivers.add(world.addDriver("Driver " + i, 2000, Nationality.GBR, Gender.MALE, driverRatings[i], NEUTRAL, false));
    }

    // The same references looked up in another world, e.g. one loaded from a save
    TestWorld(TestWorld from, World world){
        this.world = world;
        pyramid = world.pyramid(from.pyramid.getID());
        simple = world.scoringSystem(from.simple.getId());
        bonus = world.scoringSystem(from.bonus.getId());
        formula = world.series(from.formula.getId());
        road = world.track(from.road.getId());
        oval = world.track(from.oval.getId());
        from.orgs.forEach(o -> orgs.add(world.organization(o.getId())));
        from.teams.forEach(t -> teams.add(world.team(t.getId())));
        from.drivers.forEach(d -> drivers.add(world.driver(d.getId())));
    }

    // Adds series 1 "Junior" (tier 2, 2 cars, 3-5 teams) with teams 3-5 (one per
    // organization, rating 1.0) and drivers 6-11 (born 2004, rating 1.0), all signed
    // for one season. Tier 1 minimum salary doubles to $400k once a second tier exists.
    Series addJunior(){
        Series junior = world.addSeries("Junior", pyramid.getID(), 2, 2, 3, 5, simple.getId(), TEST_LENGTH);
        for(int i = 0; i < 3; i++)
            teams.add(world.addStartingTeam("Junior " + i, junior.getId(), o(i), Nationality.GBR, 1.0, NEUTRAL));
        for(int i = 0; i < 6; i++)
            drivers.add(world.addDriver("Junior driver " + i, 2004, Nationality.GBR, Gender.MALE, 1.0, NEUTRAL, false));
        return junior;
    }

    void signJuniorGrid(){
        for(int i = 0; i < 6; i++)
            signRace(d(6 + i), t(3 + i / 2), 1);
    }

    long d(int index){
        return drivers.get(index).getId();
    }
    long t(int index){
        return teams.get(index).getId();
    }
    long o(int index){
        return orgs.get(index).getId();
    }

    static List<Long> salaries(int seasons, long amount){
        List<Long> list = new ArrayList<>();
        for(int i = 0; i < seasons; i++)
            list.add(amount);
        return list;
    }

    // Races per series in the calendar set automatically when a test walks past step 5
    int defaultRaces = 1;

    // Walks the offseason forward to the given step through the real API, setting
    // default calendars on the way past step 5 if the test hasn't set any
    void toStep(int step){
        while(world.phase() == World.Phase.OFFSEASON && world.offseasonStep() < step){
            if(world.offseasonStep() == 1)
                new io.rollingstart.engine.FinanceEngine(new RandomDiceRoller(new java.util.Random(0))).settle(world);
            if(world.offseasonStep() == 8 && needsRookies())
                new io.rollingstart.engine.RookieGenerator(new RandomDiceRoller(new java.util.Random(0)), NAMES).generate(world);
            if(world.offseasonStep() == 10 && world.teams().stream().anyMatch(t -> t.getStatus() == TeamStatus.ACTIVE && world.openRaceSeats(t.getId()) > 0))
                new io.rollingstart.engine.MarketEngine(new RandomDiceRoller(new java.util.Random(0))).raceMarket(world);
            if(world.offseasonStep() == 4 && !world.newTeamsPlanned())
                world.planNewTeams(NO_EXPANSION);
            if(world.offseasonStep() == 5 && world.upcomingCalendars().isEmpty())
                world.setCalendars(calendars(defaultRaces));
            world.advanceOffseason();
        }
    }

    // Dice for planning new teams: expansion rolls always fail, or always succeed
    static final DiceRoller NO_EXPANSION = new DiceRoller(){
        public int roll(int sides){ return 1; }
        public double fraction(){ return 0.999999; }
    };
    static final DiceRoller ALWAYS_EXPAND = new DiceRoller(){
        public int roll(int sides){ return 1; }
        public double fraction(){ return 0.0; }
    };

    // Step 4: plans new teams (required ones only, or with every expansion roll succeeding)
    java.util.List<PlannedTeam> plan(){
        toStep(4);
        return world.planNewTeams(NO_EXPANSION);
    }
    java.util.List<PlannedTeam> planExpansion(){
        toStep(4);
        return world.planNewTeams(ALWAYS_EXPAND);
    }

    static final io.rollingstart.engine.NameGenerator NAMES = new io.rollingstart.engine.NameGenerator();

    // True when free agents who can sign anywhere don't outnumber the open seats
    private boolean needsRookies(){
        int year = world.upcomingYear();
        int open = world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE).mapToInt(t -> world.openRaceSeats(t.getId())).sum();
        long free = world.drivers().stream().filter(d -> d.getStatus() != DriverStatus.RETIRED && world.raceContractOf(d.getId(), year, 1).isEmpty()
            && world.absenceCovering(d.getId(), year, 1).isEmpty() && world.allSeries().stream().noneMatch(s -> world.isBarred(d.getId(), s.getId()))).count();
        return free < open;
    }

    // Pushes an organization's balance just below its debt threshold, so it may cut a team
    void underThreshold(long organizationId){
        toStep(4);
        long target = -world.organizationDebtThreshold(organizationId) - 1;
        world.adjustBalance(organizationId, target - world.organization(organizationId).getBalance());
    }

    // Folds a team the intended way: its organization goes under its threshold first
    void fold(long teamId){
        underThreshold(world.team(teamId).getOrganizationId());
        world.foldTeam(teamId);
    }

    Map<Long, List<Long>> calendars(int races){
        Map<Long, List<Long>> calendars = new LinkedHashMap<>();
        for(Series s : world.allSeries()){
            List<Long> calendar = new ArrayList<>();
            for(int i = 0; i < races; i++)
                calendar.add(road.getId());
            calendars.put(s.getId(), calendar);
        }
        return calendars;
    }

    SeatContract signRace(long driverId, long teamId, int seasons){
        if(world.phase() == World.Phase.OFFSEASON && world.offseasonStep() != 7)
            toStep(10);
        int start = world.phase() == World.Phase.IN_SEASON ? world.currentSeason().get().getYear() : world.upcomingYear();
        return world.addSeatContract(driverId, teamId, ContractType.RACE, start + seasons - 1, salaries(seasons, world.minimumSalary(teamId)), false, false, java.util.Optional.empty());
    }

    SeatContract signReserve(long driverId, long teamId){
        if(world.phase() == World.Phase.OFFSEASON && world.offseasonStep() != 7)
            toStep(11);
        int start = world.phase() == World.Phase.IN_SEASON ? world.currentSeason().get().getYear() : world.upcomingYear();
        return world.addSeatContract(driverId, teamId, ContractType.RESERVE, start, salaries(1, world.getRules().economy().minimumReserveSalary(world.minimumSalary(teamId))), false, false, java.util.Optional.empty());
    }

    // Basic world plus free agent driver 6 ("Sub", 1.0), in the second season (six
    // races) after two rounds in which driver 1 (expected 2nd, at team 0 both seasons)
    // finished last: driver 1 is at risk of a mid-season drop
    static TestWorld strugglingDriverOne(){
        return secondSeason(w -> {}, w -> {}, 2, 0, 2, 3, 4, 5, 1);
    }

    // As above, with extra setup (before season 1; Sub is already driver 6), extra
    // signings at step 10 of the offseason (after the formula grid re-signs), and
    // `rounds` rounds of season 2 run in the given formula finishing order
    static TestWorld secondSeason(java.util.function.Consumer<TestWorld> setup, java.util.function.Consumer<TestWorld> offseason, int rounds, long... order){
        TestWorld w = new TestWorld();
        w.drivers.add(w.world.addDriver("Sub", 2000, Nationality.GBR, Gender.MALE, 1.0, NEUTRAL, false));
        setup.accept(w);
        w.signFullGrid();
        w.start(1);
        w.runRound(0, 1, 2, 3, 4, 5);
        w.world.closeSeason(new FixedDiceRoller());
        w.defaultRaces = 6;
        w.signFullGrid();
        offseason.accept(w);
        w.start(6);
        for(int i = 0; i < rounds; i++)
            w.runRound(order);
        return w;
    }

    // Drivers 0-1 to team 0, 2-3 to team 1, 4-5 to team 2, for one season
    void signFullGrid(){
        for(int i = 0; i < 6; i++)
            signRace(d(i), t(i / 2), 1);
    }

    // Every series races on the road course `races` times
    Season start(int races){
        return startWith(calendars(races));
    }

    // During setup starts straight away; in an offseason sets the calendars in step 5 and starts in step 12
    Season startWith(Map<Long, List<Long>> calendars){
        if(world.phase() == World.Phase.SETUP){
            world.setCalendars(calendars);
            numberCars();
            return world.startSeason();
        }
        if(world.offseasonStep() <= 5){
            toStep(5);
            world.setCalendars(calendars);
        }
        else if(!world.upcomingCalendars().get().equals(calendars))
            throw new IllegalStateException("Calendars were set in step 5; set defaultRaces or call setCalendars earlier");
        toStep(12);
        numberCars();
        return world.startSeason();
    }

    // Gives car numbers to every race driver who needs one (fixed dice, so tests repeat)
    void numberCars(){
        if(!world.driversNeedingCarNumbers().isEmpty())
            new io.rollingstart.engine.CarNumberEngine(new RandomDiceRoller(new java.util.Random(0))).assign(world);
    }

    // Sets the next round's lineups: the given seats for some teams, and for the
    // rest their available race drivers with any other seats empty
    void setLineups(Map<Long, List<OptionalLong>> overrides){
        numberCars();
        Season season = world.currentSeason().get();
        int year = season.getYear();
        int round = world.completedRounds() + 1;
        Map<Long, List<OptionalLong>> all = new LinkedHashMap<>();
        for(Series s : world.allSeries()){
            if(season.trackFor(s.getId(), round).isEmpty())
                continue;
            for(Team team : world.activeTeamsIn(s.getId())){
                if(overrides.containsKey(team.getId())){
                    all.put(team.getId(), overrides.get(team.getId()));
                    continue;
                }
                List<OptionalLong> seats = new ArrayList<>();
                for(long driverId : world.raceDriversOf(team.getId(), year, round))
                    if(world.absenceCovering(driverId, year, round).isEmpty())
                        seats.add(OptionalLong.of(driverId));
                while(seats.size() < s.seatsPerTeam())
                    seats.add(OptionalLong.empty());
                world.enduranceDriverOf(team.getId(), year, round).ifPresent(d ->
                    seats.add(world.enduranceDriverAvailable(d, year, round) ? OptionalLong.of(d) : OptionalLong.empty()));
                all.put(team.getId(), seats);
            }
        }
        world.setLineups(all);
    }

    void defaultLineups(){
        setLineups(Map.of());
    }

    private boolean lineupsSet(){
        int round = world.completedRounds() + 1;
        Team first = world.activeTeamsIn(formula.getId()).get(0);
        return world.lineupOf(first.getId(), world.currentSeason().get().getYear(), round).isPresent();
    }

    // Runs the next round: default lineups (unless already set), then each series finishes in the given
    // driver order (or lineup order when none is given)
    void runRound(Map<Long, long[]> finishingOrders){
        if(!lineupsSet())
            defaultLineups();
        int round = world.completedRounds() + 1;
        for(Series s : world.allSeries()){
            if(world.currentSeason().get().trackFor(s.getId(), round).isEmpty())
                continue;   // weekend off
            long[] order = finishingOrders.get(s.getId());
            world.addRaceResult(s.getId(), order == null || order.length == 0 ? entries(s.getId(), lineupOrderRolls(s.getId())) : entries(s.getId(), orderRolls(s.getId(), order)));
        }
    }

    void runRound(long... formulaOrder){
        runRound(Map.of(formula.getId(), formulaOrder));
    }

    // Race rolls that make drivers finish in the given order (qualifying roll 50 for all)
    Map<Long, int[]> orderRolls(long seriesId, long... order){
        double[] targets = {220, 185, 150, 115, 80, 45, 30, 20};
        // Scale the targets down so no roll needs to exceed the d100
        double scale = 1;
        for(int i = 0; i < order.length; i++)
            scale = Math.min(scale, 100 * effective(seriesId, order[i]) / targets[Math.min(i, targets.length - 1)]);
        Map<Long, int[]> rolls = new LinkedHashMap<>();
        for(int i = 0; i < order.length; i++){
            double effective = effective(seriesId, order[i]);
            rolls.put(order[i], new int[]{50, (int) Math.max(11, Math.floor(scale * targets[Math.min(i, targets.length - 1)] / effective))});
        }
        return rolls;
    }

    private Map<Long, int[]> lineupOrderRolls(long seriesId){
        List<Long> order = new ArrayList<>();
        for(Car car : cars(seriesId, Map.of()))
            order.add(car.driverId);
        long[] array = order.stream().mapToLong(Long::longValue).toArray();
        return orderRolls(seriesId, array);
    }

    private double effective(long seriesId, long driverId){
        for(Car car : cars(seriesId, Map.of()))
            if(car.driverId == driverId)
                return car.effective();
        throw new IllegalArgumentException("Driver " + driverId + " is not in a lineup");
    }

    private record Car(long driverId, long teamId, double driverRating, double driverAdjustment, double teamRating, double teamAdjustment, int qualifyingRoll, int raceRoll){
        double effective(){
            return Math.round((driverRating + driverAdjustment + teamRating + teamAdjustment) * 100.0) / 100.0;
        }
    }

    private List<Car> cars(long seriesId, Map<Long, int[]> rolls){
        Season season = world.currentSeason().get();
        int round = world.completedRounds() + 1;
        TrackType type = world.track(season.trackFor(seriesId, round).getAsLong()).getTrackType();
        List<Car> cars = new ArrayList<>();
        for(Team team : world.activeTeamsIn(seriesId)){
            Lineup lineup = world.lineupOf(team.getId(), season.getYear(), round).orElseThrow();
            TeamRatingSnapshot teamRating = world.carRating(season, team.getId(), seriesId);
            for(long driverId : lineup.drivers()){
                int[] roll = rolls.getOrDefault(driverId, new int[]{50, 50});
                cars.add(new Car(driverId, team.getId(), season.startingDriverRating(driverId).getAsDouble(),
                    world.driver(driverId).getTrackAdjustments().getAdjustment(type), teamRating.rating(),
                    teamRating.trackAdjustments().getAdjustment(type), roll[0], roll[1]));
            }
        }
        // Drivers named in the rolls come first, in that order, so ties follow it
        List<Long> named = new ArrayList<>(rolls.keySet());
        cars.sort(Comparator.comparingInt(c -> named.contains(c.driverId) ? named.indexOf(c.driverId) : Integer.MAX_VALUE));
        return cars;
    }

    // A valid result for the next round of a series from each driver's {qualifying, race} rolls
    List<RaceEntry> entries(long seriesId, Map<Long, int[]> rolls){
        RaceRules raceRules = world.getRules().race();
        Series s = world.series(seriesId);
        ScoringSystem scoring = world.scoringSystem(s.getScoringSystemId());
        Season season = world.currentSeason().get();
        int round = world.completedRounds() + 1;
        int laps = world.totalLapsFor(seriesId, season.getYear(), round);
        double distanceKm = laps * world.track(season.trackFor(seriesId, round).getAsLong()).getLengthMetres() / 1000.0;
        List<Car> cars = cars(seriesId, rolls);

        List<Car> grid = new ArrayList<>(cars.stream().filter(c -> !raceRules.isDnq(c.qualifyingRoll)).toList());
        grid.sort(Comparator.comparingDouble((Car c) -> raceRules.scoreRoll(c.qualifyingRoll) * c.effective()).reversed());
        Map<Long, Integer> gridPositions = new HashMap<>();
        for(int i = 0; i < grid.size(); i++)
            gridPositions.put(grid.get(i).driverId, i + 1);

        Map<Long, FinishStatus> statuses = new HashMap<>();
        Map<Long, Double> bonuses = new HashMap<>();
        Map<Long, Double> scores = new HashMap<>();
        for(Car car : cars){
            if(!gridPositions.containsKey(car.driverId)){
                statuses.put(car.driverId, FinishStatus.DNQ);
                continue;
            }
            double gridBonus = raceRules.gridBonusPercent(gridPositions.get(car.driverId), grid.size());
            bonuses.put(car.driverId, gridBonus);
            scores.put(car.driverId, raceRules.scoreRoll(car.raceRoll) * car.effective() * (1 + gridBonus / 100.0));
            statuses.put(car.driverId, raceRules.statusFor(car.raceRoll, distanceKm));
        }
        List<Car> order = new ArrayList<>(cars);
        order.sort(Comparator.comparing((Car c) -> statuses.get(c.driverId))
            .thenComparing(Comparator.comparingDouble((Car c) -> statuses.get(c.driverId).ordersByScore() ? -scores.get(c.driverId) : 0)));

        Map<Long, Integer> positions = new HashMap<>();
        int next = 1;
        for(Car car : order)
            if(statuses.get(car.driverId).hasRacePosition())
                positions.put(car.driverId, next++);

        Long fastest = null;
        Car best = null;
        for(Car car : order){
            if(!statuses.get(car.driverId).isEligibleForFastestLap())
                continue;
            if(best == null || car.raceRoll > best.raceRoll || (car.raceRoll == best.raceRoll && car.effective() > best.effective()))
                best = car;
        }
        if(best != null && scoring.isEligibleForFastestLap(positions.get(best.driverId)))
            fastest = best.driverId;

        List<RaceEntry> entries = new ArrayList<>();
        int finisher = 0;
        for(Car car : order){
            FinishStatus status = statuses.get(car.driverId);
            boolean raced = status != FinishStatus.DNQ;
            Integer position = positions.get(car.driverId);
            boolean pole = raced && gridPositions.get(car.driverId) == 1;
            boolean fastestLap = fastest != null && fastest == car.driverId;
            int points = (status.isClassified() ? scoring.pointsForPosition(position) : 0) + (pole ? scoring.getPoleBonus() : 0) + (fastestLap ? scoring.getFastestLapBonus() : 0);
            OptionalInt lapsCompleted = OptionalInt.empty();
            OptionalLong time = OptionalLong.empty();
            if(raced){
                if(status == FinishStatus.FINISHED){
                    lapsCompleted = OptionalInt.of(laps);
                    time = OptionalLong.of(5_400_000L + 1_000L * finisher++);
                }
                else if(status == FinishStatus.DNS)
                    lapsCompleted = OptionalInt.of(0);
                else
                    lapsCompleted = OptionalInt.of(laps / 2);
            }
            entries.add(new RaceEntry(car.driverId, car.teamId, car.driverRating, car.driverAdjustment, car.teamRating, car.teamAdjustment,
                car.qualifyingRoll, raceRules.scoreRoll(car.qualifyingRoll) * car.effective(),
                raced ? OptionalInt.of(gridPositions.get(car.driverId)) : OptionalInt.empty(),
                raced ? OptionalInt.of(car.raceRoll) : OptionalInt.empty(),
                raced ? OptionalDouble.of(bonuses.get(car.driverId)) : OptionalDouble.empty(),
                raced ? OptionalDouble.of(scores.get(car.driverId)) : OptionalDouble.empty(),
                lapsCompleted, time, status,
                position == null ? OptionalInt.empty() : OptionalInt.of(position),
                points, pole, fastestLap));
        }
        return entries;
    }

    // A copy of an entry with different points and fastest lap flag
    static RaceEntry withPoints(RaceEntry e, int points, boolean fastestLap){
        return new RaceEntry(e.driverId(), e.teamId(), e.driverRating(), e.driverTrackAdjustment(), e.teamRating(), e.teamTrackAdjustment(),
            e.qualifyingRoll(), e.qualifyingScore(), e.gridPosition(), e.raceRoll(), e.gridBonusPercent(), e.raceScore(),
            e.lapsCompleted(), e.raceTimeMillis(), e.status(), e.position(), points, e.pole(), fastestLap);
    }

    static RaceEntry withRolls(RaceEntry e, int qualifyingRoll, OptionalInt raceRoll){
        return new RaceEntry(e.driverId(), e.teamId(), e.driverRating(), e.driverTrackAdjustment(), e.teamRating(), e.teamTrackAdjustment(),
            qualifyingRoll, e.qualifyingScore(), e.gridPosition(), raceRoll, e.gridBonusPercent(), e.raceScore(),
            e.lapsCompleted(), e.raceTimeMillis(), e.status(), e.position(), e.points(), e.pole(), e.fastestLap());
    }

    static RaceEntry withDriverRating(RaceEntry e, double driverRating){
        return new RaceEntry(e.driverId(), e.teamId(), driverRating, e.driverTrackAdjustment(), e.teamRating(), e.teamTrackAdjustment(),
            e.qualifyingRoll(), e.qualifyingScore(), e.gridPosition(), e.raceRoll(), e.gridBonusPercent(), e.raceScore(),
            e.lapsCompleted(), e.raceTimeMillis(), e.status(), e.position(), e.points(), e.pole(), e.fastestLap());
    }
}
