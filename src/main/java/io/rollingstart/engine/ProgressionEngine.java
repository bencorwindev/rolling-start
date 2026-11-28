package io.rollingstart.engine;

import io.rollingstart.AcademyContract;
import io.rollingstart.ContractType;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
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
// so they're left alone. Dice order: drivers by ID, then teams by ID.
public final class ProgressionEngine {
    private final DiceRoller dice;

    public ProgressionEngine(DiceRoller dice){
        if(dice == null)
            throw new IllegalArgumentException("Dice roller must not be null");
        this.dice = dice;
    }

    // Step 2: driver progression, team ratings and car specialty rerolls
    public void progress(World world){
        Season season = closedSeason(world);
        int year = season.getYear();
        ProgressionRules rules = world.getRules().progression();
        Map<Long, Integer> placesAbove = placesAboveExpected(world, season);
        for(Driver driver : List.copyOf(world.drivers())){
            if(driver.getStatus() == DriverStatus.RETIRED || driver.getDebutSeason() > year)
                continue;
            int age = driver.ageAtThisTime(year);
            double change = rules.ageChange(age, driver.isProdigy());
            if(wasInAcademy(world, driver.getId(), year))
                change += rules.academyBonus();
            if(wasReserve(world, season, driver.getId()))
                change += rules.reserveBonus();
            change += rules.resultsChange(placesAbove.getOrDefault(driver.getId(), 0));
            change += dice.between(-rules.randomRange(), rules.randomRange());
            world.changeDriverRating(driver.getId(), clean(driver.getRating() + change));
        }
        for(Team team : List.copyOf(world.teams())){
            if(team.getStatus() != TeamStatus.ACTIVE || team.getFirstSeason() > year)
                continue;
            double rating = team.getRating() + rules.teamReversionShare() * (rules.teamCenter() - team.getRating())
                + dice.between(-rules.teamRandomRange(), rules.teamRandomRange());
            world.changeTeamRating(team.getId(), clean(rating));
            if(rules.specialtyRerollChance() > 0 && dice.chance(rules.specialtyRerollChance()))
                world.changeTeamTrackAdjustments(team.getId(), Specialties.roll(dice, rules));
        }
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
