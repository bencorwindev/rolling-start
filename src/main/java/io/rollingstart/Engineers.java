package io.rollingstart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 2.0: a world's race engineers, their contracts and whose car each ran every season. Changes
// are made while a career is set up and in offseason step 11 (EngineerEngine).
public final class Engineers {
    private final World world;
    private final Map<Long, Engineer> engineers = new LinkedHashMap<>();
    private final Map<Long, Long> byDriver = new HashMap<>();
    private final Map<Long, EngineerContract> contracts = new LinkedHashMap<>();
    private final Map<Long, List<Long>> contractsByEngineer = new HashMap<>();
    private final Map<Integer, Map<Long, EngineerSeat>> seats = new java.util.TreeMap<>();   // season, then engineer

    Engineers(World world){
        this.world = world;
    }

    // ---------------------------------------------------------------- changes

    public Engineer add(String name, int yearOfBirth, Nationality nationality, Gender gender, double strategy, double reactions){
        world.requireEngineerMarket();
        return store(new Engineer(engineers.size(), name, yearOfBirth, nationality, gender, null, world.upcomingYear(), strategy, reactions));
    }

    // A retired driver comes back as a race engineer
    public Engineer addFormerDriver(long driverId, double strategy, double reactions){
        world.requireEngineerMarket();
        Driver driver = world.driver(driverId);
        if(driver.getStatus() != DriverStatus.RETIRED)
            throw new IllegalStateException(driver.getName() + " is still racing");
        if(world.owners().formerDriver(driverId).filter(o -> world.owners().isOwner(o.getId())).isPresent())
            throw new IllegalStateException(driver.getName() + " owns an organization");
        if(byDriver.containsKey(driverId))
            throw new IllegalStateException(driver.getName() + " has already been an engineer");
        return store(new Engineer(engineers.size(), driver.getName(), driver.getYearOfBirth(), driver.getNationality(), driver.getGender(), driverId, world.upcomingYear(), strategy, reactions));
    }

    public void changeSkills(long engineerId, double strategy, double reactions){
        world.requireEngineerMarket();
        active(engineerId).changeSkills(strategy, reactions);
    }

    // Retires after the season just played
    public void retire(long engineerId){
        world.requireEngineerMarket();
        Engineer engineer = active(engineerId);
        if(contractOf(engineerId, world.upcomingYear()).isPresent())
            end(engineerId, EngineerContract.End.RETIRED);
        engineer.retire(world.upcomingYear() - 1);
    }

    // At what they ask for
    public EngineerContract sign(long engineerId, long teamId, int endSeason){
        return sign(engineerId, teamId, endSeason, ask(engineerId, teamId));
    }

    public EngineerContract sign(long engineerId, long teamId, int endSeason, long salary){
        world.requireEngineerMarket();
        active(engineerId);
        int year = world.upcomingYear();
        Team team = world.team(teamId);
        if(team.getStatus() != TeamStatus.ACTIVE)
            throw new IllegalStateException(team.getName() + " no longer races");
        if(contractOf(engineerId, year).isPresent())
            throw new IllegalStateException(engineer(engineerId).getName() + " is already under contract");
        if(of(teamId, year).size() >= world.series(team.getSeriesId()).getCarsPerTeam())
            throw new IllegalStateException(team.getName() + " has an engineer for every car");
        return store(new EngineerContract(contracts.size(), engineerId, teamId, year, endSeason, null, salary));
    }

    // Ends a contract before the upcoming season
    public void end(long engineerId, EngineerContract.End reason){
        world.requireEngineerMarket();
        int year = world.upcomingYear();
        EngineerContract c = contractOf(engineerId, year).orElseThrow(() -> new IllegalStateException(engineer(engineerId).getName() + " has no contract to end"));
        if(c.startSeason() == year)
            throw new IllegalStateException(engineer(engineerId).getName() + " has only just signed");
        contracts.put(c.id(), new EngineerContract(c.id(), c.engineerId(), c.teamId(), c.startSeason(), year - 1, reason, c.salary()));
    }

    // Contracts from before anyone was paid (a starting field, early 2.0 test careers) get what's usual
    void payEveryone(int season){
        for(EngineerContract c : List.copyOf(contracts.values()))
            if(c.covers(season) && c.salary() == 0)
                contracts.put(c.id(), new EngineerContract(c.id(), c.engineerId(), c.teamId(), c.startSeason(), c.endSeason(), c.ended(), ask(c.engineerId(), c.teamId())));
    }

    // Whose car each engineer under contract runs next season, replacing any earlier choice
    public void assign(List<EngineerSeat> upcoming){
        world.requireEngineerMarket();
        int year = world.upcomingYear();
        Map<Long, EngineerSeat> next = new LinkedHashMap<>();
        Set<Long> drivers = new HashSet<>();
        for(EngineerSeat seat : upcoming){
            if(seat.season() != year || contractOf(seat.engineerId(), year).filter(c -> c.teamId() == seat.teamId()).isEmpty())
                throw new IllegalArgumentException("Engineer " + seat.engineerId() + " isn't under contract with that team for " + year);
            if(next.put(seat.engineerId(), seat) != null || (seat.driverId() != null && !drivers.add(seat.driverId())))
                throw new IllegalArgumentException("An engineer runs one car, and a driver has one engineer");
        }
        seats.put(year, next);
    }

    // ---------------------------------------------------------------- lookups

    public Engineer engineer(long id){
        Engineer engineer = engineers.get(id);
        if(engineer == null)
            throw new IllegalArgumentException("There is no engineer " + id);
        return engineer;
    }
    public Collection<Engineer> all(){
        return Collections.unmodifiableCollection(engineers.values());
    }
    public Collection<EngineerContract> contracts(){
        return Collections.unmodifiableCollection(contracts.values());
    }
    // What an engineer asks a team for, a season, to the nearest hundred dollars; nothing outside Organization mode
    public long ask(long engineerId, long teamId){
        if(world.player().isEmpty())
            return 0;
        Engineer e = engineer(engineerId);
        SpendingRules rules = world.getRules().spending();
        return pay(teamId, rules.basePay() + rules.skillPay() * (e.getStrategy() + e.getReactions()) / 2);
    }
    // The least a team can offer one
    public long leastPay(long teamId){
        return pay(teamId, world.getRules().spending().basePay());
    }
    // Like the drivers' minimum, pay shrinks with the team's race seats; the rules' shares are for FULL_PAY_SEATS
    private long pay(long teamId, double share){
        int seats = world.series(world.team(teamId).getSeriesId()).seatsPerTeam();
        return Math.round(world.debtThreshold(teamId) * share * FULL_PAY_SEATS / Math.max(FULL_PAY_SEATS, seats) / 100.0) * 100;
    }
    private static final int FULL_PAY_SEATS = 2;
    public long salaries(long teamId, int season){
        return contracts.values().stream().filter(c -> c.teamId() == teamId && c.covers(season)).mapToLong(EngineerContract::salary).sum();
    }
    // Who a driver is, or was, as an engineer
    public Optional<Engineer> formerDriver(long driverId){
        return Optional.ofNullable(byDriver.get(driverId)).map(engineers::get);
    }
    public List<EngineerContract> contractsOf(long engineerId){
        return contractsByEngineer.getOrDefault(engineerId, List.of()).stream().map(contracts::get).toList();
    }
    public Optional<EngineerContract> contractOf(long engineerId, int season){
        return contractsOf(engineerId).stream().filter(c -> c.covers(season)).findFirst();
    }
    // A team's engineers under contract for a season
    public List<Engineer> of(long teamId, int season){
        return contracts.values().stream().filter(c -> c.teamId() == teamId && c.covers(season)).map(c -> engineers.get(c.engineerId())).toList();
    }
    public List<EngineerSeat> seatsIn(int season){
        return List.copyOf(seats.getOrDefault(season, Map.of()).values());
    }
    public Optional<EngineerSeat> seatOf(long engineerId, int season){
        return Optional.ofNullable(seats.getOrDefault(season, Map.of()).get(engineerId));
    }
    public List<EngineerSeat> seatsOf(long engineerId){
        return seats.values().stream().map(m -> m.get(engineerId)).filter(java.util.Objects::nonNull).toList();
    }

    // Seasons in a row, back from this one, the engineer ran this driver's car
    public int seasonsTogether(long engineerId, long driverId, int season){
        int n = 0;
        while(seatOf(engineerId, season - n).filter(s -> s.driverId() != null && s.driverId() == driverId).isPresent())
            n++;
        return n;
    }

    // Who runs each of a team's cars in a race, given the cars' crews in order: an engineer goes
    // with their driver, and any left over take the cars left over, so a stand-in gets the
    // engineer of the car. Null for a car without one.
    public List<Engineer> forCars(long teamId, int season, List<List<Long>> crews){
        List<EngineerSeat> left = new ArrayList<>(seats.getOrDefault(season, Map.of()).values().stream().filter(s -> s.teamId() == teamId).toList());
        List<Engineer> found = new ArrayList<>(Collections.nCopies(crews.size(), null));
        for(int car = 0; car < crews.size(); car++)
            for(EngineerSeat seat : left)
                if(seat.driverId() != null && crews.get(car).contains(seat.driverId())){
                    found.set(car, engineers.get(seat.engineerId()));
                    left.remove(seat);
                    break;
                }
        for(int car = 0; car < crews.size() && !left.isEmpty(); car++)
            if(found.get(car) == null)
                found.set(car, engineers.get(left.remove(0).engineerId()));
        return found;
    }

    // The engineer who goes along with a guest driver, if theirs does
    public Optional<Engineer> ofDriver(long teamId, long driverId, int season){
        return seats.getOrDefault(season, Map.of()).values().stream().filter(s -> s.teamId() == teamId && s.driverId() != null && s.driverId() == driverId)
            .map(s -> engineers.get(s.engineerId())).findFirst();
    }

    // How good a car's strategy calls are: its engineer's skill and their time with the crew
    public double strategy(Engineer engineer, List<Long> crew, int season){
        return engineer == null ? TeamRatingSnapshot.AVERAGE_CREW : withPartnership(engineer, engineer.getStrategy(), crew, season);
    }

    // How quickly they answer rain and safety cars, worked out the same way
    public double reactions(Engineer engineer, List<Long> crew, int season){
        return engineer == null ? TeamRatingSnapshot.AVERAGE_CREW : withPartnership(engineer, engineer.getReactions(), crew, season);
    }

    private double withPartnership(Engineer engineer, double skill, List<Long> crew, int season){
        int together = crew.stream().mapToInt(d -> seasonsTogether(engineer.getId(), d, season)).max().orElse(0);
        return Math.min(CarParts.MAX, skill + world.getRules().engineers().partnershipBonus(together));
    }

    private Engineer active(long id){
        Engineer engineer = engineer(id);
        if(!engineer.isActive())
            throw new IllegalStateException(engineer.getName() + " has retired");
        return engineer;
    }

    // ---------------------------------------------------------------- storing and saves

    private Engineer store(Engineer engineer){
        engineers.put(engineer.getId(), engineer);
        engineer.getDriverId().ifPresent(d -> byDriver.put(d, engineer.getId()));
        return engineer;
    }
    private EngineerContract store(EngineerContract contract){
        contracts.put(contract.id(), contract);
        contractsByEngineer.computeIfAbsent(contract.engineerId(), k -> new ArrayList<>()).add(contract.id());
        return contract;
    }

    WorldSave.EngineersSave toSave(){
        if(engineers.isEmpty())
            return null;
        return new WorldSave.EngineersSave(
            engineers.values().stream().map(e -> new WorldSave.EngineerSave(e.getId(), e.getName(), e.getYearOfBirth(), e.getNationality(), e.getGender(), e.getDriverId().orElse(null),
                e.getFirstSeason(), e.getStrategy(), e.getReactions(), e.getLastSeason().orElse(null))).toList(),
            List.copyOf(contracts.values()),
            seats.values().stream().flatMap(m -> m.values().stream()).toList());
    }

    void restore(WorldSave.EngineersSave save){
        if(save == null)
            return;
        for(WorldSave.EngineerSave e : save.engineers()){
            check(e.id() == engineers.size(), "engineer");
            check(e.driverId() == null || (world.driver(e.driverId()).getStatus() == DriverStatus.RETIRED && !byDriver.containsKey(e.driverId())), "engineer");
            Engineer loaded = store(new Engineer(e.id(), e.name(), e.yearOfBirth(), e.nationality(), e.gender(), e.driverId(), e.firstSeason(), e.strategy(), e.reactions()));
            if(e.lastSeason() != null)
                loaded.retire(e.lastSeason());
        }
        for(EngineerContract c : save.contracts()){
            check(c.id() == contracts.size(), "engineer contract");
            engineer(c.engineerId());
            world.team(c.teamId());
            check(contractsOf(c.engineerId()).stream().allMatch(o -> o.endSeason() < c.startSeason() || o.startSeason() > c.endSeason()), "engineer contract");
            store(c);
        }
        for(EngineerSeat s : save.seats()){
            engineer(s.engineerId());
            world.team(s.teamId());
            if(s.driverId() != null)
                world.driver(s.driverId());
            check(seats.computeIfAbsent(s.season(), k -> new LinkedHashMap<>()).put(s.engineerId(), s) == null, "engineer seat");
        }
    }

    private static void check(boolean valid, String what){
        if(!valid)
            throw new IllegalArgumentException("The save has an invalid " + what);
    }
}
