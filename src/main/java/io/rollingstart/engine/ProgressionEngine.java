package io.rollingstart.engine;

import io.rollingstart.AcademyContract;
import io.rollingstart.CarParts;
import io.rollingstart.ContractType;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.Powertrain;
import io.rollingstart.ProgressionRules;
import io.rollingstart.RetirementRules;
import io.rollingstart.SeatContract;
import io.rollingstart.Season;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Offseason step 2 (rating changes) and step 3 (retirements), for the season just
// closed. Drivers who debut or teams founded for the upcoming season haven't raced,
// so they're left alone. Dice order: drivers by ID, then
// powertrains by ID, then teams by ID (aerodynamics, chassis, reliability,
// pit crew).
public final class ProgressionEngine {
    private final DiceRoller dice;

    public ProgressionEngine(DiceRoller dice){
        if(dice == null)
            throw new IllegalArgumentException("Dice roller must not be null");
        this.dice = dice;
    }

    // Step 2: driver progression, powertrains and car parts
    public void progress(World world){
        Season season = closedSeason(world);
        int year = season.getYear();
        ProgressionRules rules = world.getRules().progression();
        Map<Long, Integer> placesAbove = placesAboveExpected(world, season);
        Map<Long, Double> facilities = facilitiesBonuses(world, season);
        for(Driver driver : List.copyOf(world.drivers())){
            if(driver.getStatus() == DriverStatus.RETIRED || driver.getDebutSeason() > year)
                continue;
            int age = driver.ageAtThisTime(year);
            double change = rules.ageChange(age, driver.isProdigy());
            if(wasInAcademy(world, driver.getId(), year))
                change += rules.academyBonus();
            if(wasReserve(world, season, driver.getId()))
                change += rules.reserveBonus();
            change += facilities.getOrDefault(driver.getId(), 0.0);   // 2.0
            change += rules.resultsChange(placesAbove.getOrDefault(driver.getId(), 0));
            change += dice.between(-rules.randomRange(), rules.randomRange());
            world.changeDriverRating(driver.getId(), clean(driver.getRating() + change));
        }
        double range = world.getRules().car().partRange(rules.teamRandomRange());
        for(Powertrain p : world.powertrains())
            if(p.isActive() && !p.isIndependent())   // the independent supplier's stays average
                world.changePowertrain(p.getId(), drift(p.getPerformance(), rules, range), drift(p.getReliability(), rules, range));
        for(Team team : List.copyOf(world.teams())){
            if(team.getStatus() != TeamStatus.ACTIVE || team.getFirstSeason() > year)
                continue;
            CarParts parts = team.getCarParts();
            world.changeCarParts(team.getId(), new CarParts(drift(parts.aerodynamics(), rules, range), drift(parts.chassis(), rules, range), drift(parts.reliability(), rules, range)));
            world.changePitCrew(team.getId(), drift(team.getPitCrew(), rules, range));
        }
    }

    private double drift(double part, ProgressionRules rules, double range){
        return CarParts.clamp(clean(part + rules.teamReversionShare() * (rules.teamCenter() - part) + dice.between(-range, range)));
    }

    // Step 3: retirements, by age, whether the driver raced last season, and whether they're signed for next season
    public void retire(World world){
        Season season = closedSeason(world);
        int year = season.getYear();
        RetirementRules rules = world.getRules().retirement();
        int riskAge = world.getRules().career().retirementRiskAge();
        for(Driver driver : List.copyOf(world.drivers())){
            if(driver.getStatus() == DriverStatus.RETIRED || driver.getDebutSeason() > year)
                continue;
            boolean raced = hadRaceSeat(world, season, driver.getId());
            boolean signed = world.raceContractOf(driver.getId(), year + 1, 1).isPresent();
            double chance = rules.chance(driver.ageAtThisTime(year), raced, signed, riskAge);
            if(chance >= 1 || (chance > 0 && dice.chance(chance)))
                world.retireDriver(driver.getId());
        }
    }

    // Removes floating-point error (1.4 + 0.025 = 1.42499...) so ratings round half up as intended
    private static double clean(double rating){
        return Math.round(rating * 1_000_000.0) / 1_000_000.0;
    }

    private static Season closedSeason(World world){
        if(world.phase() != World.Phase.OFFSEASON)
            throw new IllegalStateException("Progression and retirement happen in the offseason");
        return world.currentSeason().get();
    }

    // Organization mode: what each team's race and reserve drivers gained or lost from its facilities,
    // against its series' average. Empty when nobody's differ, as in the commissioner's game.
    private static Map<Long, Double> facilitiesBonuses(World world, Season season){
        Map<Long, Double> bonuses = new HashMap<>();
        if(world.player().isEmpty())
            return bonuses;
        io.rollingstart.SpendingRules rules = world.getRules().spending();
        for(io.rollingstart.Series series : world.allSeries()){
            List<Team> teams = world.activeTeamsIn(series.getId());
            double average = teams.stream().mapToDouble(Team::getFacilities).average().orElse(0);
            for(Team team : teams)
                for(SeatContract c : world.contractsOfTeam(team.getId()))
                    if((c.getType() == ContractType.RACE || c.getType() == ContractType.RESERVE) && c.isActiveIn(season.getYear(), season.roundCount()))
                        bonuses.merge(c.getDriverId(), Math.max(-rules.facilitiesMost(), Math.min(rules.facilitiesMost(), rules.facilitiesBonus() * (team.getFacilities() - average))), (a, b) -> Math.abs(a) > Math.abs(b) ? a : b);
        }
        return bonuses;
    }

    private static boolean wasInAcademy(World world, long driverId, int year){
        return world.academyOf(driverId, year).filter((AcademyContract a) -> a.getJoinedSeason() <= year).isPresent();
    }

    private static boolean wasReserve(World world, Season season, long driverId){
        return activeAtSomeRound(world, season, driverId, ContractType.RESERVE);
    }

    private static boolean hadRaceSeat(World world, Season season, long driverId){
        return activeAtSomeRound(world, season, driverId, ContractType.RACE);
    }

    private static boolean activeAtSomeRound(World world, Season season, long driverId, ContractType type){
        for(SeatContract contract : world.contractsOfDriver(driverId))
            if(contract.getType() == type)
                for(int round = 1; round <= season.roundCount(); round++)
                    if(contract.isActiveIn(season.getYear(), round))
                        return true;
        return false;
    }

    // Expected championship position minus actual for each driver with both
    // (positive = beat expectations); drivers without either are left out
    private static Map<Long, Integer> placesAboveExpected(World world, Season season){
        Map<Long, Integer> places = new HashMap<>();
        for(long seriesId : season.getCalendars().keySet()){
            world.expectedPositions(season.getYear(), seriesId).forEach((driverId, expected) -> {
                int actual = world.resultPosition(driverId, season.getYear(), seriesId);   // regular season for a series with playoffs
                if(actual > 0)
                    places.put(driverId, expected - actual);
            });
        }
        return places;
    }
}
