package io.rollingstart.engine;

import io.rollingstart.AcademyContract;
import io.rollingstart.AcademyRules;
import io.rollingstart.ContractType;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.MarketRules;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.RandomDiceRoller;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

// Offseason step 9: academy recruitment, after rookies are generated and before
// the race market. Organizations offer places to the drivers they rank highest,
// each driver holds their best offer, and an organization turned down moves on
// to its next choice until it holds as many drivers as its style recruits.
// Drivers always accept their best offer: a place costs them nothing.
//
// Dice are used in a fixed order: every organization's valuation of every
// eligible driver (organizations, then drivers, by ID), then every driver's
// rating of every recruiting academy (drivers, then organizations, by ID).
public final class AcademyEngine {
    private final DiceRoller dice;

    public AcademyEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    public List<AcademyContract> recruit(World world){
        if(world.offseasonStep() != 9)
            throw new IllegalStateException("This runs in offseason step 9" + (world.offseasonStep() > 0 ? "; the offseason is at step " + world.offseasonStep() : ""));
        int upcoming = world.upcomingYear();
        List<AcademyContract> joined = new ArrayList<>();
        match(world, recruiting(world, upcoming), eligible(world, upcoming), upcoming).holding().entrySet().stream().sorted(Map.Entry.comparingByKey())
            .forEach(e -> joined.add(world.addAcademyContract(e.getKey(), e.getValue())));
        return List.copyOf(joined);
    }

    // 2.0: how likely each driver is to join an organization that offers them a place, from what the
    // others would offer them (LOOKS times over). Drivers on the list count as that choice, the rest as
    // the next one after it. Its own dice, so looking changes nothing.
    public static Map<Long, Double> chances(World world, long organizationId, List<Long> list){
        int upcoming = world.upcomingYear();
        AcademyEngine engine = new AcademyEngine(new RandomDiceRoller(new Random(31L * upcoming + organizationId)));
        Organization own = world.organization(organizationId);
        List<Organization> others = recruiting(world, upcoming).stream().filter(o -> o.getId() != organizationId).toList();
        List<Driver> eligible = eligible(world, upcoming);
        Pull pull = engine.pull(world, own, upcoming);
        Map<Long, Double> chances = new HashMap<>();
        for(int look = 0; look < LOOKS; look++){
            Match match = engine.match(world, others, eligible, upcoming);
            for(Driver driver : eligible){
                Long best = match.holding().get(driver.getId());
                if(best == null || engine.appeal(world, pull, driver, upcoming) + world.getRules().academy().pickBonus(list.contains(driver.getId()) ? list.indexOf(driver.getId()) : list.size()) > match.appeal().get(driver.getId()).get(best))
                    chances.merge(driver.getId(), 1.0 / LOOKS, Double::sum);
            }
        }
        return chances;
    }
    private static final int LOOKS = 20;

    private static List<Organization> recruiting(World world, int upcoming){
        return world.organizations().stream().filter(o -> world.runsAcademy(o.getId()) && placesLeft(world, o, upcoming) > 0).toList();
    }
    private static List<Driver> eligible(World world, int upcoming){
        return world.drivers().stream().filter(d -> isEligible(world, d, upcoming)).toList();
    }

    // Who holds whose offer in the end (driver -> organization), and how each driver rates each academy
    private record Match(Map<Long, Long> holding, Map<Long, Map<Long, Double>> appeal){}

    private Match match(World world, List<Organization> recruiting, List<Driver> eligible, int upcoming){
        if(recruiting.isEmpty() || eligible.isEmpty())
            return new Match(Map.of(), Map.of());

        // Each organization's preference list, best first
        Map<Long, List<Long>> preferences = new LinkedHashMap<>();
        java.util.Set<String> members = new java.util.HashSet<>();   // 1.3.1: driver:organization pairs that ever had a place, looked up once
        for(AcademyContract a : world.academyContracts())
            members.add(a.getDriverId() + ":" + a.getOrganizationId());
        for(Organization organization : recruiting){
            Map<Long, Double> values = new HashMap<>();
            for(Driver driver : eligible)
                if(!members.contains(driver.getId() + ":" + organization.getId()) && inReach(world, organization, driver, upcoming))
                    values.put(driver.getId(), value(world, organization, driver, upcoming));
            if(world.playerRuns(io.rollingstart.StaffArea.ACADEMY, organization.getId())){   // 2.0: the owner's own list
                preferences.put(organization.getId(), world.player().get().getAcademyTargets().stream().filter(values::containsKey).toList());
                continue;
            }
            preferences.put(organization.getId(), values.keySet().stream()
                .sorted(Comparator.comparingDouble((Long id) -> -values.get(id)).thenComparingLong(id -> id)).toList());
        }

        // Each driver's rating of each academy
        List<Pull> pulls = recruiting.stream().map(o -> pull(world, o, upcoming)).toList();
        Map<Long, Map<Long, Double>> appeal = new HashMap<>();
        for(Driver driver : eligible){
            Map<Long, Double> ratings = new HashMap<>();
            for(Pull pull : pulls)
                ratings.put(pull.organizationId(), appeal(world, pull, driver, upcoming));
            appeal.put(driver.getId(), ratings);
        }
        for(Map.Entry<Long, List<Long>> list : preferences.entrySet())   // 2.0: an academy's first choices feel wanted
            for(int choice = 0; choice < Math.min(AcademyRules.PICKS, list.getValue().size()); choice++)
                appeal.get(list.getValue().get(choice)).merge(list.getKey(), world.getRules().academy().pickBonus(choice), Double::sum);

        // Organization-proposing deferred acceptance with each organization's places as its capacity
        Map<Long, Integer> next = new HashMap<>();
        Map<Long, Integer> held = new HashMap<>();
        Map<Long, Long> holding = new HashMap<>();   // driver -> organization
        boolean proposed = true;
        while(proposed){
            proposed = false;
            for(Organization organization : recruiting){
                long orgId = organization.getId();
                List<Long> list = preferences.get(orgId);
                int capacity = placesLeft(world, organization, upcoming);
                while(held.getOrDefault(orgId, 0) < capacity && next.getOrDefault(orgId, 0) < list.size()){
                    long driverId = list.get(next.merge(orgId, 1, Integer::sum) - 1);
                    proposed = true;
                    Long current = holding.get(driverId);
                    if(current == null || prefers(appeal.get(driverId), orgId, current)){
                        if(current != null)
                            held.merge(current, -1, Integer::sum);
                        holding.put(driverId, orgId);
                        held.merge(orgId, 1, Integer::sum);
                    }
                }
            }
        }

        return new Match(holding, appeal);
    }

    // 23 or younger next season, not retired, not in an academy, no tier-1 seat next season
    public static boolean isEligible(World world, Driver driver, int upcoming){
        if(driver.getStatus() == DriverStatus.RETIRED || driver.ageAtThisTime(upcoming) > world.getRules().career().academyMaxJoinAge())
            return false;
        if(world.academyOf(driver.getId(), upcoming).isPresent())
            return false;
        return world.raceContractOf(driver.getId(), upcoming, 1).filter(c -> world.series(world.team(c.getTeamId()).getSeriesId()).isTopTier()).isEmpty();
    }

    // Rating + weighted potential, times the market's random factor, + a bonus for the organization's own drivers
    public double value(World world, Organization organization, Driver driver, int upcoming){
        AcademyRules rules = world.getRules().academy();
        MarketRules market = world.getRules().market();
        double potential = world.getRules().progression().potential(driver.ageAtThisTime(upcoming), driver.isProdigy());
        double value = (driver.getRating() + rules.potentialWeight() * potential) * dice.between(market.teamValuationMin(), market.teamValuationMax());
        return value + (racesFor(world, driver.getId(), organization.getId(), upcoming) ? rules.ownDriverBonus() : 0);
    }

    // What's the same for every driver: the best team's prestige x tier score, shrunk for an oversized
    // academy; 2.0: what its record and the room in it add, and where its teams are from
    private record Pull(long organizationId, double best, double extra, Set<Nationality> homes){}

    private Pull pull(World world, Organization organization, int upcoming){
        AcademyRules rules = world.getRules().academy();
        MarketRules market = world.getRules().market();
        double best = 0;
        int seats = 0;
        Set<Nationality> homes = new HashSet<>();
        for(Team team : world.activeTeamsOf(organization.getId())){
            Series series = world.series(team.getSeriesId());
            best = Math.max(best, world.pyramid(series.getPyramidId()).getPrestige() * market.tierScore(series.getTier()));
            seats += series.seatsPerTeam();
            homes.add(team.getNationality());
        }
        int members = world.academyMembers(organization.getId(), upcoming).size();
        int over = Math.max(0, members - (int) Math.floor(rules.sizeMultiple() * seats));
        double extra = rules.seatBonus() * (seats == 0 ? 0 : (double) seats / (seats + members)) + (rules.recordBonus() > 0 ? rules.recordBonus() * record(world, organization.getId(), upcoming) : 0);
        return new Pull(organization.getId(), best * Math.pow(rules.oversizeFactor(), over), extra, homes);
    }

    // The share of an academy's drivers of the last ten seasons who have raced in a top series since they joined;
    // a new academy gets the benefit of the doubt
    private static double record(World world, long organizationId, int upcoming){
        int joined = 0, made = 0;
        for(AcademyContract a : world.academyContracts()){
            if(a.getOrganizationId() != organizationId || a.getJoinedSeason() >= upcoming || a.getJoinedSeason() < upcoming - AcademyRules.RECORD_SEASONS)
                continue;
            joined++;
            if(world.contractsOfDriver(a.getDriverId()).stream().anyMatch(c -> c.getType() == ContractType.RACE && c.getStartSeason() >= a.getJoinedSeason()
                    && world.series(world.team(c.getTeamId()).getSeriesId()).isTopTier()))
                made++;
        }
        return (made + 2.0) / (joined + 2.0);
    }

    // That pull times the market's random factor, + loyalty when the driver races for the organization, + a team from home
    public double appeal(World world, Organization organization, Driver driver, int upcoming){
        return appeal(world, pull(world, organization, upcoming), driver, upcoming);
    }
    private double appeal(World world, Pull pull, Driver driver, int upcoming){
        AcademyRules rules = world.getRules().academy();
        MarketRules market = world.getRules().market();
        double appeal = pull.best() * dice.between(market.driverValuationMin(), market.driverValuationMax());
        return appeal + pull.extra() + (pull.homes().contains(driver.getNationality()) ? rules.homeBonus() : 0)
            + (racesFor(world, driver.getId(), pull.organizationId(), upcoming) ? rules.loyaltyBonus() : 0);
    }

    // 1.3: an academy recruits in its own pyramids: rookies, free agents, and drivers racing next
    // season in a pyramid where the organization has a team
    public static boolean inReach(World world, Organization organization, Driver driver, int upcoming){
        Optional<SeatContract> seat = world.raceContractOf(driver.getId(), upcoming, 1);
        if(seat.isEmpty())
            return true;
        long pyramid = world.series(world.team(seat.get().getTeamId()).getSeriesId()).getPyramidId();
        return world.activeTeamsOf(organization.getId()).stream().anyMatch(t -> world.series(t.getSeriesId()).getPyramidId() == pyramid);
    }

    // Places an organization may still fill this offseason
    private static int placesLeft(World world, Organization organization, int upcoming){
        long joined = world.academyContracts().stream().filter(a -> a.getOrganizationId() == organization.getId() && a.getJoinedSeason() == upcoming).count();
        return (int) Math.max(0, world.academyPlaces(organization.getId()) - joined);
    }

    private static boolean racesFor(World world, long driverId, long organizationId, int upcoming){
        Optional<SeatContract> seat = world.raceContractOf(driverId, upcoming, 1);
        return seat.isPresent() && world.team(seat.get().getTeamId()).getOrganizationId() == organizationId;
    }

    // Higher appeal wins; an exact tie goes to the lower organization ID
    private static boolean prefers(Map<Long, Double> ratings, long challenger, long current){
        int compare = Double.compare(ratings.get(challenger), ratings.get(current));
        return compare > 0 || (compare == 0 && challenger < current);
    }
}
