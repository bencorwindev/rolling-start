package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.Engineer;
import io.rollingstart.EngineerContract;
import io.rollingstart.EngineerRules;
import io.rollingstart.EngineerSeat;
import io.rollingstart.Engineers;
import io.rollingstart.Gender;
import io.rollingstart.Nationality;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// 2.0: the race engineers' year, once the drivers have their seats (a new career's starting
// field, or the end of offseason step 11): they age and retire, former drivers join, some
// follow their driver to another team, and teams sign one for every car without one.
public final class EngineerEngine {
    private static final int YOUNGEST = 24, OLDEST_NEW = 34, MIN_FORMER_DRIVER = 18;

    private final DiceRoller dice;
    private final NameGenerator names;

    public EngineerEngine(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    public void arrange(World world){
        boolean first = world.engineers().all().isEmpty();
        turnYear(world);
        hire(world, first);
        pair(world);
    }

    // The end of step 10, once the race seats are settled: everything before anyone is hired
    public void turnYear(World world){
        boolean first = world.engineers().all().isEmpty();
        if(!first && world.phase() == World.Phase.OFFSEASON){
            age(world);
            endLostContracts(world);
        }
        formerDrivers(world, first);
        if(!first && world.phase() == World.Phase.OFFSEASON){
            leaveWithDrivers(world);
            if(world.playerOrganization().isPresent())
                fillPool(world, false);   // 2.0: so the owner can look around
        }
    }

    // Step 11: every car still without an engineer gets one
    public void hireAndPair(World world){
        hire(world, world.engineers().contracts().isEmpty());
        pair(world);
    }

    // New engineers come in until there are enough for every free car and some to spare
    private List<Engineer> fillPool(World world, boolean first){
        int year = world.upcomingYear();
        int needed = openCars(world).values().stream().mapToInt(i -> i).sum() + (int) Math.ceil(cars(world) * world.getRules().engineers().spareShare());
        List<Engineer> free = new ArrayList<>(world.engineers().all().stream().filter(e -> e.isActive() && world.engineers().contractOf(e.getId(), year).isEmpty()).toList());
        while(free.size() < needed)
            free.add(newEngineer(world, first));
        return free;
    }

    // ---------------------------------------------------------------- the owner's own choices (2.0)

    // Free engineers, best first, and whether each would join the team: the best of them wait for
    // the cars free at better teams, unless they worked here last season
    public record Candidate(Engineer engineer, boolean interested){}
    public static List<Candidate> candidates(World world, long teamId){
        int year = world.upcomingYear();
        Team team = world.team(teamId);
        Comparator<Team> ranking = Comparator.comparingDouble((Team t) -> -world.seatScore(world.series(t.getSeriesId()))).thenComparingDouble(t -> -t.getRating());
        Map<Long, Integer> open = openCars(world);
        int waiting = activeTeams(world).stream().filter(t -> ranking.compare(t, team) < 0).mapToInt(t -> open.get(t.getId())).sum();
        List<Engineer> free = world.engineers().all().stream().filter(e -> e.isActive() && world.engineers().contractOf(e.getId(), year).isEmpty())
            .sorted(Comparator.comparingDouble(EngineerEngine::skill).reversed().thenComparingLong(Engineer::getId)).toList();
        List<Candidate> found = new ArrayList<>();
        for(int i = 0; i < free.size(); i++)
            found.add(new Candidate(free.get(i), i >= waiting || world.engineers().contractOf(free.get(i).getId(), year - 1).filter(c -> c.teamId() == teamId).isPresent()));
        return found;
    }

    // The least and most the player can offer one: never less than an engineer of no skill asks
    public static long least(World world, long teamId){
        return world.engineers().leastPay(teamId);
    }
    public static long most(World world, long engineerId, long teamId){
        long ask = world.engineers().ask(engineerId, teamId);
        return Math.max(ask, Math.min(Math.round(ask * world.getRules().spending().payCap()), DevelopmentEngine.available(world, world.team(teamId).getOrganizationId())));
    }
    // How likely an engineer is to turn the player down at this pay
    public static double refusal(World world, long engineerId, long teamId, boolean interested, long salary){
        io.rollingstart.SpendingRules rules = world.getRules().spending();
        double pay = (double) salary / Math.max(1, world.engineers().ask(engineerId, teamId));
        double chance = (interested ? rules.settled() : rules.waiting()) + (pay < 1 ? world.getRules().offers().underpaid() * (1 - pay) : -rules.engineerOverpaid() * (pay - 1));
        return Math.max(world.getRules().offers().leastRefusal(), Math.min(world.getRules().offers().mostRefusal(), chance));
    }

    // The player's offer; empty if they turn it down, which rules out asking again this offseason
    public java.util.Optional<EngineerContract> hireFor(World world, long engineerId, long teamId, int seasons, long salary){
        requirePlayers(world, teamId);
        if(seasons < 1 || seasons > world.getRules().engineers().maxContract())
            throw new IllegalArgumentException("Engineers sign for 1 to " + world.getRules().engineers().maxContract() + " seasons");
        Candidate candidate = candidates(world, teamId).stream().filter(c -> c.engineer().getId() == engineerId).findFirst()
            .orElseThrow(() -> new IllegalStateException(world.engineers().engineer(engineerId).getName() + " isn't free"));
        if(world.engineers().of(teamId, world.upcomingYear()).size() >= world.series(world.team(teamId).getSeriesId()).getCarsPerTeam())
            throw new IllegalStateException(world.team(teamId).getName() + " has an engineer for every car");
        if(world.requirePlayer().getEngineersRefused().contains(engineerId))
            throw new IllegalStateException(candidate.engineer().getName() + " has already turned you down");
        if(salary < least(world, teamId) || salary > most(world, engineerId, teamId))
            throw new IllegalArgumentException("Offer from $" + least(world, teamId) + " to $" + most(world, engineerId, teamId) + " a season");
        if(dice.chance(refusal(world, engineerId, teamId, candidate.interested(), salary))){
            world.engineerRefused(engineerId);
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(world.engineers().sign(engineerId, teamId, world.upcomingYear() + seasons - 1, salary));
    }
    public void letGo(World world, long engineerId){
        requirePlayers(world, world.engineers().contractOf(engineerId, world.upcomingYear()).orElseThrow(() -> new IllegalStateException("They're not under contract")).teamId());
        world.engineers().end(engineerId, EngineerContract.End.LET_GO);
    }
    private static void requirePlayers(World world, long teamId){
        if(!world.playerRuns(io.rollingstart.StaffArea.ENGINEERS, world.team(teamId).getOrganizationId()))
            throw new IllegalStateException("Your staff decide this; take it over first");
    }

    // Setup only: teams changed after the starting field was made
    public void fillGaps(World world){
        if(world.drivers().isEmpty())
            return;
        if(activeTeams(world).stream().anyMatch(t -> open(world, t) > 0))
            hire(world, world.engineers().all().isEmpty());
        pair(world);
    }

    // A season older: skills move, and the oldest retire, as do some who found no car for a season
    private void age(World world){
        EngineerRules rules = world.getRules().engineers();
        int year = world.upcomingYear();
        for(Engineer e : List.copyOf(world.engineers().all())){
            if(!e.isActive())
                continue;
            int age = e.ageIn(year);
            boolean idle = world.engineers().contractOf(e.getId(), year - 1).isEmpty();
            double chance = age < rules.firstRetirementAge() ? 0 : Math.min(1, (age - rules.firstRetirementAge() + 1.0) / (rules.lastRetirementAge() - rules.firstRetirementAge() + 1));
            if(idle)
                chance = Math.max(chance, 0.3);
            if(chance > 0 && dice.chance(chance)){
                world.engineers().retire(e.getId());
                continue;
            }
            double step = age <= rules.primeAge() ? rules.skillGrowth() : -rules.skillDecline();
            world.engineers().changeSkills(e.getId(), e.getStrategy() + step + vary(rules.skillVariation()), e.getReactions() + step + vary(rules.skillVariation()));
        }
    }

    // Teams that are gone, and teams with fewer cars than engineers (the least able go)
    private void endLostContracts(World world){
        int year = world.upcomingYear();
        Map<Long, List<Engineer>> staff = staff(world);
        staff.forEach((teamId, list) -> {
            Team team = world.team(teamId);
            boolean gone = team.getStatus() != TeamStatus.ACTIVE;
            int keep = gone ? 0 : world.series(team.getSeriesId()).getCarsPerTeam();
            List<Engineer> ranked = list.stream().sorted(Comparator.comparingDouble(EngineerEngine::skill).reversed()).toList();
            for(int i = keep; i < ranked.size(); i++)
                if(world.engineers().contractOf(ranked.get(i).getId(), year).get().startSeason() < year)
                    world.engineers().end(ranked.get(i).getId(), gone ? EngineerContract.End.TEAM_GONE : EngineerContract.End.NO_CAR);
        });
    }

    // Retired drivers take up the job: some as they stop, a few years later. In a career's first
    // year with engineers they're at most one in six.
    private void formerDrivers(World world, boolean first){
        EngineerRules rules = world.getRules().engineers();
        int year = world.upcomingYear(), joined = 0, most = first ? Math.max(1, cars(world) / 6) : Integer.MAX_VALUE;
        for(Driver d : world.drivers()){
            if(joined >= most)
                return;
            int age = d.ageAtThisTime(year);
            if(d.getStatus() != DriverStatus.RETIRED || age >= rules.returnBefore() || age < MIN_FORMER_DRIVER || world.engineers().formerDriver(d.getId()).isPresent()
                    || world.owners().formerDriver(d.getId()).filter(o -> world.owners().isOwner(o.getId())).isPresent())
                continue;
            double chance = first || d.getRetiredSeason() == year - 1 ? rules.formerDriverChance() : rules.returnChance();
            if(!(chance > 0) || !dice.chance(chance))
                continue;
            long raced = world.contractsOfDriver(d.getId()).stream().filter(c -> c.getType() == io.rollingstart.ContractType.RACE).mapToInt(c -> c.getEndSeason() - c.getStartSeason() + 1).sum();
            double start = rules.newSkill() + Math.min(rules.formerDriverMax(), raced * rules.formerDriverStep());
            world.engineers().addFormerDriver(d.getId(), rolled(start, rules), rolled(start, rules));
            joined++;
        }
    }

    // An engineer whose driver left may follow them, if the new team has a car free, or just go
    private void leaveWithDrivers(World world){
        EngineerRules rules = world.getRules().engineers();
        int year = world.upcomingYear();
        Map<Long, Integer> open = openCars(world);
        for(EngineerSeat seat : world.engineers().seatsIn(year - 1)){
            Engineer e = world.engineers().engineer(seat.engineerId());
            if(!e.isActive() || seat.driverId() == null)
                continue;
            Long next = world.raceContractOf(seat.driverId(), year, 1).map(SeatContract::getTeamId).orElse(null);
            if(next != null && next == seat.teamId())
                continue;
            boolean bound = world.engineers().contractOf(e.getId(), year).isPresent();
            boolean room = next != null && open.getOrDefault(next, 0) > 0;
            double chance = room ? Math.min(1, rules.followChance() + rules.followStep() * (world.engineers().seasonsTogether(e.getId(), seat.driverId(), year - 1) - 1)) : bound ? rules.quitChance() : 0;
            if(!(chance > 0) || !dice.chance(chance))
                continue;
            if(bound){
                world.engineers().end(e.getId(), EngineerContract.End.DRIVER_LEFT);
                open.computeIfPresent(seat.teamId(), (k, v) -> v + 1);
            }
            if(room){
                sign(world, e, next);
                open.merge(next, -1, Integer::sum);
            }
        }
    }

    // The best teams choose first, each taking the engineer who looks best to it; new engineers
    // come in until there are enough for every car and some to spare
    private void hire(World world, boolean first){
        EngineerRules rules = world.getRules().engineers();
        int year = world.upcomingYear();
        Map<Long, Integer> open = openCars(world);
        List<Engineer> free = fillPool(world, first);

        List<Team> teams = activeTeams(world).stream().sorted(Comparator.comparingDouble((Team t) -> -world.seatScore(world.series(t.getSeriesId()))).thenComparingDouble(t -> -t.getRating())).toList();
        Map<Long, Long> lastTeam = new HashMap<>();
        Map<Long, Set<Long>> racedFor = new HashMap<>();
        for(Engineer e : free){
            world.engineers().contractOf(e.getId(), year - 1).ifPresent(c -> lastTeam.put(e.getId(), c.teamId()));
            e.getDriverId().ifPresent(d -> {
                Set<Long> raced = new HashSet<>();
                world.contractsOfDriver(d).forEach(c -> raced.add(c.getTeamId()));
                racedFor.put(e.getId(), raced);
            });
        }
        int most = teams.stream().mapToInt(t -> open.get(t.getId())).max().orElse(0);
        for(int round = 0; round < most; round++)   // one each before anyone takes a second
            for(Team team : teams){
                if(open.get(team.getId()) <= round)
                    continue;
                Engineer best = null;
                double bestValue = 0;
                for(Engineer e : free){
                    double value = skill(e) + vary(rules.scoutingError()) + (Objects.equals(lastTeam.get(e.getId()), team.getId()) ? rules.loyalty() : 0)
                        + (racedFor.getOrDefault(e.getId(), Set.of()).contains(team.getId()) ? rules.formerTeamPull() : 0);
                    if(best == null || value > bestValue){
                        best = e;
                        bestValue = value;
                    }
                }
                sign(world, best, team.getId());
                free.remove(best);
            }
    }

    // Pairs that can go on do; then each team's best engineer left gets its best driver left
    private void pair(World world){
        int year = world.upcomingYear();
        Map<Long, List<Engineer>> staff = staff(world);
        List<EngineerSeat> seats = new ArrayList<>();
        for(Team team : activeTeams(world)){
            List<Engineer> left = new ArrayList<>(staff.getOrDefault(team.getId(), List.of()));
            left.sort(Comparator.comparingDouble(EngineerEngine::skill).reversed());
            List<Long> drivers = new ArrayList<>(world.raceDriversOf(team.getId(), year, 1));
            drivers.sort(Comparator.comparingDouble((Long d) -> -world.driver(d).getRating()));
            for(Engineer e : List.copyOf(left)){
                Long partner = world.engineers().seatOf(e.getId(), year - 1).map(EngineerSeat::driverId).orElse(null);
                if(partner != null && drivers.remove(partner)){
                    seats.add(new EngineerSeat(year, e.getId(), team.getId(), partner));
                    left.remove(e);
                }
            }
            for(Engineer e : left)
                seats.add(new EngineerSeat(year, e.getId(), team.getId(), drivers.isEmpty() ? null : drivers.remove(0)));
        }
        world.engineers().assign(seats);
    }

    private void sign(World world, Engineer engineer, long teamId){
        world.engineers().sign(engineer.getId(), teamId, world.upcomingYear() + dice.roll(world.getRules().engineers().maxContract()) - 1);
    }

    // A young engineer, or in a career's first year one of any age with the experience that goes with it
    private Engineer newEngineer(World world, boolean anyAge){
        EngineerRules rules = world.getRules().engineers();
        int oldest = anyAge ? rules.firstRetirementAge() : OLDEST_NEW;
        int age = YOUNGEST + dice.roll(oldest - YOUNGEST + 1) - 1;
        double start = rules.newSkill() + (anyAge ? rules.skillGrowth() * Math.max(0, Math.min(age, rules.primeAge()) - (YOUNGEST + OLDEST_NEW) / 2) : 0);
        Nationality nationality = new RookieGenerator(dice, names).nationality(world, world.getRules().generation());
        double femaleShare = world.getRules().generation().femaleShare();
        boolean female = femaleShare > 0 && dice.chance(femaleShare);
        return world.engineers().add(names.name(nationality, female, dice), world.upcomingYear() - age, nationality, female ? Gender.FEMALE : Gender.MALE, rolled(start, rules), rolled(start, rules));
    }

    private double rolled(double center, EngineerRules rules){
        return rules.newSkillSpread() > 0 ? Weighted.clustered(dice, center, rules.newSkillSpread()) : center;
    }
    private double vary(double range){
        return range > 0 ? dice.between(-range, range) : 0;
    }
    private static double skill(Engineer e){
        return (e.getStrategy() + e.getReactions()) / 2;
    }

    private static List<Team> activeTeams(World world){
        return world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE).toList();
    }
    private static int cars(World world){
        return activeTeams(world).stream().mapToInt(t -> world.series(t.getSeriesId()).getCarsPerTeam()).sum();
    }
    private static int open(World world, Team team){
        return world.series(team.getSeriesId()).getCarsPerTeam() - world.engineers().of(team.getId(), world.upcomingYear()).size();
    }
    // Every team's engineers under contract for the coming season
    private static Map<Long, List<Engineer>> staff(World world){
        Map<Long, List<Engineer>> staff = new java.util.LinkedHashMap<>();
        for(EngineerContract c : world.engineers().contracts())
            if(c.covers(world.upcomingYear()))
                staff.computeIfAbsent(c.teamId(), k -> new ArrayList<>()).add(world.engineers().engineer(c.engineerId()));
        return staff;
    }
    private static Map<Long, Integer> openCars(World world){
        Map<Long, List<Engineer>> staff = staff(world);
        Map<Long, Integer> open = new HashMap<>();
        for(Team team : activeTeams(world))
            open.put(team.getId(), Math.max(0, world.series(team.getSeriesId()).getCarsPerTeam() - staff.getOrDefault(team.getId(), List.of()).size()));
        return open;
    }
}
