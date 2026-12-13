package io.rollingstart.engine;

import io.rollingstart.AcademyContract;
import io.rollingstart.AcademyRules;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.MarketRules;
import io.rollingstart.Organization;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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

        List<Organization> recruiting = new ArrayList<>();
        for(Organization organization : world.organizations())
            if(world.runsAcademy(organization.getId()) && placesLeft(world, organization, upcoming) > 0)
                recruiting.add(organization);
        List<Driver> eligible = world.drivers().stream().filter(d -> isEligible(world, d, upcoming)).toList();
        if(recruiting.isEmpty() || eligible.isEmpty())
            return List.of();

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
            preferences.put(organization.getId(), values.keySet().stream()
                .sorted(Comparator.comparingDouble((Long id) -> -values.get(id)).thenComparingLong(id -> id)).toList());
        }

        // Each driver's rating of each academy
        Map<Long, Map<Long, Double>> appeal = new HashMap<>();
        for(Driver driver : eligible){
            Map<Long, Double> ratings = new HashMap<>();
            for(Organization organization : recruiting)
                ratings.put(organization.getId(), appeal(world, organization, driver, upcoming));
            appeal.put(driver.getId(), ratings);
        }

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

        List<AcademyContract> joined = new ArrayList<>();
        holding.entrySet().stream().sorted(Map.Entry.comparingByKey())
            .forEach(e -> joined.add(world.addAcademyContract(e.getKey(), e.getValue())));
        return List.copyOf(joined);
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

    // The best team's prestige x tier score, shrunk for an oversized academy, times the
    // market's random factor, + loyalty when the driver races for the organization
    public double appeal(World world, Organization organization, Driver driver, int upcoming){
        AcademyRules rules = world.getRules().academy();
        MarketRules market = world.getRules().market();
        double best = 0;
        int seats = 0;
        for(Team team : world.activeTeamsOf(organization.getId())){
            Series series = world.series(team.getSeriesId());
            best = Math.max(best, world.pyramid(series.getPyramidId()).getPrestige() * market.tierScore(series.getTier()));
            seats += series.seatsPerTeam();
        }
        int members = world.academyMembers(organization.getId(), upcoming).size();
        int over = Math.max(0, members - (int) Math.floor(rules.sizeMultiple() * seats));
        double appeal = best * Math.pow(rules.oversizeFactor(), over) * dice.between(market.driverValuationMin(), market.driverValuationMax());
        return appeal + (racesFor(world, driver.getId(), organization.getId(), upcoming) ? rules.loyaltyBonus() : 0);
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
        return (int) Math.max(0, world.getRules().academy().offers(organization.getManagementStyle()) - joined);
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
