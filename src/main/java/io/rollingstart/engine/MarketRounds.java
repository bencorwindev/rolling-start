package io.rollingstart.engine;

import io.rollingstart.ContractType;
import io.rollingstart.DiceRoller;
import io.rollingstart.DriverMarket;
import io.rollingstart.DriverMarket.Approach;
import io.rollingstart.DriverMarket.Bid;
import io.rollingstart.DriverMarket.Event;
import io.rollingstart.DriverMarket.Kind;
import io.rollingstart.DriverMarket.Tried;
import io.rollingstart.PastOffer;
import io.rollingstart.SeatContract;
import io.rollingstart.StaffArea;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.TransferRules;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

// 2.0, Organization mode: offseason step 10 in rounds, when the player runs the driver market
// (see DriverMarket and TransferRules). The teams and drivers judge each other as in MarketEngine.
//
// Each round: the player's drivers answer the offers they got last round, the player's new
// offers and every other team's are made, a driver without a contract keeps the best one they
// have, and a driver under contract elsewhere who gets a better seat moves at once. The
// player's own drivers are approached in every round but the last, so there is always time to
// answer and to replace them. After the last round everyone signs, and the seats still open are
// filled the way MarketEngine always does; since 2.1 the player fills their own from the drivers
// without a contract, and their staff take any they leave, for the least pay and time.
public final class MarketRounds {
    private final DiceRoller dice;

    public MarketRounds(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    public static boolean playerRuns(World world){
        return world.playerOrganization().filter(o -> world.playerRuns(StaffArea.MARKET, o.getId())).isPresent();
    }

    public void open(World world){
        if(world.driverMarket().isEmpty())
            world.setDriverMarket(DriverMarket.open(((long) dice.roll(Integer.MAX_VALUE) << 31) ^ dice.roll(Integer.MAX_VALUE)));
    }

    private static boolean roundsDone(World world){
        return world.driverMarket().filter(m -> m.round() > world.getRules().transfers().rounds()).isPresent();
    }
    private static boolean seatsOpen(World world){
        return world.playerOrganization().filter(o -> world.activeTeamsOf(o.getId()).stream().anyMatch(t -> world.openRaceSeats(t.getId()) > 0)).isPresent();
    }
    // Whether every race seat is settled
    public static boolean racesDone(World world){
        return roundsDone(world) && !seatsOpen(world);
    }
    // 2.1: the rounds are over, and the player has seats left to fill
    public static boolean fillingSeats(World world){
        return roundsDone(world) && seatsOpen(world);
    }

    // The player's teams that may still take reserves
    public static List<Team> reservePlaces(World world){
        int most = world.getRules().career().maxReservesPerTeam(), year = world.upcomingYear();
        return world.playerOrganization().map(o -> world.activeTeamsOf(o.getId())).orElse(List.of()).stream()
            .filter(t -> world.series(t.getSeriesId()).isTopTier() && world.reservesOf(t.getId(), year, 1).size() < most).toList();
    }

    // ---------------------------------------------------------------- the player's offers

    // What the organization can still promise: its balance less next season's salaries and the
    // offers it has out, apart from any to this driver
    public static long available(World world, long organizationId, long exceptDriver){
        DriverMarket market = market(world);
        long out = 0;
        for(Bid b : offersOut(market))
            if(b.driverId() != exceptDriver && world.team(b.teamId()).getOrganizationId() == organizationId)
                out += b.cost();
        for(Approach a : market.approaches())
            if(a.match() != null && a.bid().driverId() != exceptDriver)
                out += Math.max(0, a.match() - seat(world, a.bid().driverId()).get().salaryFor(world.upcomingYear()));
        return world.usableBudget(organizationId) - out;
    }

    // Seats at a team nobody is signed for or has an offer for; offers to exceptDriver don't count
    public static int freeSeats(World world, long teamId, long exceptDriver){
        return world.openRaceSeats(teamId) - (int) offersOut(market(world)).stream().filter(b -> b.teamId() == teamId && b.driverId() != exceptDriver).count();
    }

    // Who the team could sign; contracted drivers only for a step up
    public boolean couldSign(World world, long driverId, Team team){
        Optional<SeatContract> current = seat(world, driverId);
        if(current.isPresent() && roundsDone(world))
            return false;
        return engine(world).mayJoin(world, new MarketEngine.Candidate(driverId, current), team) && current.filter(c -> world.team(c.getTeamId()).getOrganizationId() == team.getOrganizationId()).isEmpty();
    }

    public void bid(World world, long driverId, long teamId, int seasons, long salary){
        DriverMarket market = open(world, driverId);
        Team team = world.team(teamId);
        if(!world.isPlayers(team.getOrganizationId()))
            throw new IllegalArgumentException(team.getName() + " isn't one of your teams");
        if(freeSeats(world, teamId, driverId) < 1)
            throw new IllegalStateException(team.getName() + " has no seat free: every one has a driver or an offer out");
        if(!couldSign(world, driverId, team))
            throw new IllegalArgumentException(world.driver(driverId).getName() + " can't join " + team.getName());
        if(!world.getRules().career().isValidContractLength(ContractType.RACE, seasons))
            throw new IllegalArgumentException("Choose a contract length the rules allow");
        long buyout = seat(world, driverId).map(c -> world.buyout(c, team.getOrganizationId())).orElse(0L), least = world.minimumSalary(teamId), most = available(world, team.getOrganizationId(), driverId) - buyout;
        if(salary < least)
            throw new IllegalArgumentException("The least you can pay is $" + least);
        if(salary > Math.max(most, buyout > 0 ? -1 : least))   // a minimum salary can always be promised, as elsewhere
            throw new IllegalArgumentException(most < least ? "You can't afford the buyout of $" + buyout + " and a salary" : "You can promise up to $" + most + " a year");
        boolean now = roundsDone(world);   // nobody else is after them any more
        if(now)
            engine(world).sign(world, driverId, teamId, salary, seasons);
        world.recordOffer(new PastOffer(world.upcomingYear(), market.round(), driverId, teamId, salary, seasons, buyout, now ? PastOffer.Result.SIGNED : PastOffer.Result.OUT, null));
        if(now)
            return;
        List<Bid> pending = new ArrayList<>(market.pending().stream().filter(b -> b.driverId() != driverId).toList());
        pending.add(new Bid(driverId, teamId, salary, seasons, buyout));
        world.setDriverMarket(market.withOffers(market.leading(), pending, market.approaches()));
    }

    // Takes back the player's offers to a driver
    public void withdraw(World world, long driverId){
        DriverMarket market = open(world, driverId);
        world.endOffer(driverId, PastOffer.Result.WITHDRAWN, null);
        world.setDriverMarket(market.withOffers(market.leading().stream().filter(b -> b.driverId() != driverId || !players(world, b)).toList(),
            market.pending().stream().filter(b -> b.driverId() != driverId).toList(), market.approaches()));
    }

    // Better pay for a driver another team wants, or null to let them decide without it
    public void match(World world, long driverId, Long salary){
        DriverMarket market = open(world, driverId);
        if(market.approaches().stream().noneMatch(a -> a.bid().driverId() == driverId))
            throw new IllegalArgumentException("Nobody has made " + world.driver(driverId).getName() + " an offer");
        if(salary != null){
            SeatContract current = seat(world, driverId).get();
            long now = current.salaryFor(world.upcomingYear()), most = mostToKeep(world, driverId);
            if(salary <= now)
                throw new IllegalArgumentException("Offer more than the $" + now + " they earn");
            if(salary > most)
                throw new IllegalArgumentException("You can promise up to $" + most + " a year");
        }
        world.setDriverMarket(market.withOffers(market.leading(), market.pending(), market.approaches().stream().map(a -> a.bid().driverId() == driverId ? new Approach(a.bid(), salary) : a).toList()));
    }
    public static long mostToKeep(World world, long driverId){
        SeatContract current = seat(world, driverId).get();
        return current.salaryFor(world.upcomingYear()) + Math.max(0, available(world, world.team(current.getTeamId()).getOrganizationId(), driverId));
    }

    // How much better the driver likes one offer than another; a tenth or so is clear
    public double margin(World world, long driverId, Team team, long salary, Team other, long otherSalary){
        return value(engine(world), world, driverId, team, salary) - value(engine(world), world, driverId, other, otherSalary);
    }

    // ---------------------------------------------------------------- a round

    public void run(World world){
        run(world, false);
    }
    private void run(World world, boolean staff){
        DriverMarket market = market(world);
        TransferRules rules = world.getRules().transfers();
        if(racesDone(world))
            throw new IllegalStateException("The driver market is over");
        long own = world.playerOrganization().get().getId();
        if(roundsDone(world)){
            leaveToStaff(world, market, own);
            return;
        }
        MarketEngine engine = engine(world);
        List<Event> events = new ArrayList<>();
        Set<Long> settled = new HashSet<>(market.settled());
        for(Approach a : market.approaches())
            answer(world, engine, a, settled, events);

        Set<Tried> tried = new java.util.LinkedHashSet<>(market.tried());
        Map<Long, Bid> best = new LinkedHashMap<>();       // the offer each driver holds
        Map<Long, Double> worth = new HashMap<>();         // and what it's worth to them
        Map<Long, Bid> mine = new LinkedHashMap<>();       // what the player has out
        offersOut(market).stream().filter(b -> players(world, b)).forEach(b -> mine.put(b.driverId(), b));   // a new offer replaces their old one
        for(Bid b : market.leading())
            if(!players(world, b))
                hold(world, engine, b, best, worth);
        Set<Long> refused = new HashSet<>();
        for(Bid b : mine.values())
            if(!hold(world, engine, b, best, worth) && !best.containsKey(b.driverId()))
                refused.add(b.driverId());

        List<MarketEngine.Candidate> pool = engine.raceCandidates(world);
        Map<Long, MarketEngine.Candidate> byDriver = new HashMap<>();
        pool.forEach(c -> byDriver.put(c.driverId(), c));
        Map<Long, Long> limits = new HashMap<>();
        List<Team> teams = world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE && t.getOrganizationId() != own && world.openRaceSeats(t.getId()) > 0).toList();
        for(Team team : teams){
            long organization = team.getOrganizationId();
            int free = world.openRaceSeats(team.getId()) - (int) best.values().stream().filter(b -> b.teamId() == team.getId()).count(), left = free * rules.tries();
            if(free <= 0)
                continue;
            long limit = limits.computeIfAbsent(organization, o -> FinanceEngine.spendingLimit(world, o)), minimum = world.minimumSalary(team.getId());
            for(long driverId : engine.ranked(world, team, pool.stream().filter(c -> !tried.contains(new Tried(team.getId(), c.driverId())) && engine.mayJoin(world, c, team)).toList())){
                if(free <= 0 || left <= 0)
                    break;
                Optional<SeatContract> current = byDriver.get(driverId).current();
                boolean players = current.filter(c -> world.team(c.getTeamId()).getOrganizationId() == own).isPresent();
                if(players && (market.round() >= rules.rounds() || settled.contains(driverId)))
                    continue;
                long buyout = current.map(c -> world.buyout(c, organization)).orElse(0L);
                long available = limit - committed(world, best, organization) - Math.max(0, openSeats(world, best, organization) - 1) * minimum - buyout;
                if(buyout > 0 && available < minimum)
                    continue;
                Bid bid = new Bid(driverId, team.getId(), Math.max(minimum, Math.min(FinanceEngine.bid(world, driverId, team.getId()), available)), 0, buyout);
                tried.add(new Tried(team.getId(), driverId));
                if(hold(world, engine, bid, best, worth))
                    free--;
                else if(current.isEmpty() || best.containsKey(driverId))
                    left--;   // turned down for another offer; one who'd rather stay put costs no time
            }
        }

        for(Bid b : mine.values())
            if(best.get(b.driverId()) != b)
                events.add(refused.contains(b.driverId()) && !best.containsKey(b.driverId())
                    ? new Event(Kind.REFUSED, b.driverId(), b.teamId(), seat(world, b.driverId()).map(SeatContract::getTeamId).orElse(null), 0)
                    : new Event(Kind.OUTBID, b.driverId(), b.teamId(), best.get(b.driverId()).teamId(), 0));

        List<Bid> leading = new ArrayList<>();
        List<Approach> approaches = new ArrayList<>();
        boolean last = market.round() == rules.rounds();
        for(Bid b : best.values()){
            Optional<SeatContract> current = seat(world, b.driverId());
            if(current.filter(c -> world.team(c.getTeamId()).getOrganizationId() == own).isPresent())
                approaches.add(new Approach(b, null));
            else if(last || current.isPresent())
                sign(world, engine, b, events);
            else
                leading.add(b);
        }
        for(Event e : events)
            if(e.kind() == Kind.SIGNED || e.kind() == Kind.OUTBID || e.kind() == Kind.REFUSED)
                world.endOffer(e.driverId(), PastOffer.Result.valueOf(e.kind().name()), e.kind() == Kind.SIGNED ? null : e.otherTeamId());
        if(last && staff)
            engine.fillRest(world, own);
        else if(last)
            engine.fillOthers(world, own);
        world.setDriverMarket(new DriverMarket(market.seed(), market.round() + 1, leading, List.of(), approaches, List.copyOf(settled), last ? List.of() : List.copyOf(tried), events));
    }

    // The seats the player didn't fill
    private void leaveToStaff(World world, DriverMarket market, long own){
        List<Event> events = new ArrayList<>();
        for(SeatContract c : engine(world).fillCheaply(world, own)){
            long salary = c.salaryFor(world.upcomingYear());
            events.add(new Event(Kind.STAFF, c.getDriverId(), c.getTeamId(), null, salary));
            world.recordOffer(new PastOffer(world.upcomingYear(), market.round(), c.getDriverId(), c.getTeamId(), salary, c.lengthInSeasons(), 0, PastOffer.Result.STAFF, null));
        }
        world.setDriverMarket(new DriverMarket(market.seed(), market.round(), List.of(), List.of(), List.of(), market.settled(), List.of(), events));
    }

    // Their staff take over: the rounds left are run, with nothing more from the player
    public void finish(World world){
        while(!racesDone(world))
            run(world, true);
    }

    // One of the player's drivers chooses between their seat and the offer they were made
    private void answer(World world, MarketEngine engine, Approach a, Set<Long> settled, List<Event> events){
        long driverId = a.bid().driverId();
        SeatContract current = seat(world, driverId).get();
        Team from = world.team(current.getTeamId()), to = world.team(a.bid().teamId());
        long pay = a.match() != null ? a.match() : current.salaryFor(world.upcomingYear());
        if(value(engine, world, driverId, from, pay) >= value(engine, world, driverId, to, a.bid().salary())){
            settled.add(driverId);
            if(a.match() != null)
                world.raisePay(current.getId(), a.match());
            events.add(new Event(Kind.STAYED, driverId, from.getId(), to.getId(), pay));
            return;
        }
        engine.sign(world, driverId, to.getId(), a.bid().salary(), 0);
        events.add(new Event(Kind.LEFT, driverId, from.getId(), to.getId(), a.bid().buyout()));
    }

    private void sign(World world, MarketEngine engine, Bid b, List<Event> events){
        Long from = seat(world, b.driverId()).map(SeatContract::getTeamId).orElse(null);
        engine.sign(world, b.driverId(), b.teamId(), b.salary(), b.seasons());
        if(players(world, b))
            events.add(new Event(Kind.SIGNED, b.driverId(), b.teamId(), from, b.buyout()));
    }

    // Whether the driver prefers an offer to the best they have and to the seat they're in
    private static boolean hold(World world, MarketEngine engine, Bid bid, Map<Long, Bid> best, Map<Long, Double> worth){
        double value = value(engine, world, bid.driverId(), world.team(bid.teamId()), bid.salary());
        Optional<SeatContract> current = seat(world, bid.driverId());
        if(current.isPresent() && value <= value(engine, world, bid.driverId(), world.team(current.get().getTeamId()), current.get().salaryFor(world.upcomingYear())))
            return false;
        if(best.containsKey(bid.driverId()) && worth.get(bid.driverId()) >= value)
            return false;
        best.put(bid.driverId(), bid);
        worth.put(bid.driverId(), value);
        return true;
    }

    private static double value(MarketEngine engine, World world, long driverId, Team team, long salary){
        return engine.seatValue(world, driverId, team, salary, world.getRules().transfers().payCap());
    }

    private static long committed(World world, Map<Long, Bid> best, long organizationId){
        return best.values().stream().filter(b -> world.team(b.teamId()).getOrganizationId() == organizationId).mapToLong(Bid::cost).sum();
    }
    private static long openSeats(World world, Map<Long, Bid> best, long organizationId){
        return world.activeTeamsOf(organizationId).stream().mapToInt(t -> world.openRaceSeats(t.getId())).sum()
            - best.values().stream().filter(b -> world.team(b.teamId()).getOrganizationId() == organizationId).count();
    }

    private static Optional<SeatContract> seat(World world, long driverId){
        return world.raceContractOf(driverId, world.upcomingYear(), 1);
    }
    private static boolean players(World world, Bid b){
        return world.isPlayers(world.team(b.teamId()).getOrganizationId());
    }
    // Every offer that stands; one the player has made anew counts instead of their old one
    private static List<Bid> offersOut(DriverMarket market){
        Set<Long> again = new HashSet<>();
        market.pending().forEach(b -> again.add(b.driverId()));
        List<Bid> all = new ArrayList<>(market.leading().stream().filter(b -> !again.contains(b.driverId())).toList());
        all.addAll(market.pending());
        return all;
    }
    private static DriverMarket market(World world){
        return world.driverMarket().orElseThrow(() -> new IllegalStateException("The driver market isn't open"));
    }
    private static DriverMarket open(World world, long driverId){
        DriverMarket market = market(world);
        world.driver(driverId);
        if(!playerRuns(world))
            throw new IllegalStateException("Your staff run the driver market; take it over first");
        if(racesDone(world))
            throw new IllegalStateException("The race seats are settled");
        return market;
    }
    private MarketEngine engine(World world){
        return new MarketEngine(dice, market(world).seed());
    }
}
