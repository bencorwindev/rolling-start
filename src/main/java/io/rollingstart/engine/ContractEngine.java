package io.rollingstart.engine;

import io.rollingstart.AcademyContract;
import io.rollingstart.AcademyExitReason;
import io.rollingstart.CareerRules;
import io.rollingstart.ContractEndReason;
import io.rollingstart.ContractRules;
import io.rollingstart.ContractType;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.SeatContract;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.StaffArea;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

// Offseason step 6 (contract endings), step 7 (re-signing) and step 12 (graduations). Dice are used in
// contract ID order: academy drops, release clauses; then for each expiring
// contract the team's decision, the driver's answer, the length and the clause.
//
// Re-signed drivers are offered their ask when the organization can afford it,
// never less than the minimum; reserves get the reserve salary rule.
public final class ContractEngine {
    private final DiceRoller dice;

    public ContractEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    // Step 6: barred champions, academy exits (age, no seat, drops) and release clauses
    public void endContracts(World world){
        requireStep(world, 6);
        world.withSteadyExpectations(() -> { endContractsNow(world); return null; });   // 1.3.1: expected positions worked out once
    }

    private void endContractsNow(World world){
        int closed = world.currentSeason().get().getYear();
        int upcoming = closed + 1;
        CareerRules career = world.getRules().career();
        ContractRules rules = world.getRules().contracts();

        for(SeatContract contract : List.copyOf(world.seatContracts()))
            if(coversNextSeason(contract, upcoming) && contract.getType() == ContractType.RACE
                    && world.isBarred(contract.getDriverId(), world.team(contract.getTeamId()).getSeriesId()))
                world.terminateContract(contract.getId(), ContractEndReason.BARRED_CHAMPION);

        for(SeatContract contract : List.copyOf(world.seatContracts()))   // 2.1: men in a series that's become women only
            if(coversNextSeason(contract, upcoming) && !world.openToGender(contract.getDriverId(), world.team(contract.getTeamId()).getSeriesId()))
                world.terminateContract(contract.getId(), ContractEndReason.WOMEN_ONLY);

        for(AcademyContract place : List.copyOf(world.academyContracts())){
            if(place.hasExited() || place.getJoinedSeason() > closed)
                continue;
            long driverId = place.getDriverId();
            if(world.driver(driverId).ageAtThisTime(upcoming) >= career.academyExitAge())
                world.exitAcademy(place.getId(), AcademyExitReason.AGE_LIMIT);
            else if(noSeatLongEnough(world, place, closed, career.academyNoSeatSeasons()))
                world.exitAcademy(place.getId(), AcademyExitReason.NO_SEAT);
            else{
                int streak = world.consecutiveUnderperformances(driverId);
                if(world.playerRuns(StaffArea.ACADEMY, place.getOrganizationId()))
                    continue;   // 2.0: the owner lets them go themselves
                boolean dropped = streak >= career.academyDropCertainAfter()
                    || (streak >= career.academyDropChanceAfter() && rules.academyDropChance() > 0 && dice.chance(rules.academyDropChance()));
                if(dropped)
                    world.exitAcademy(place.getId(), AcademyExitReason.DROPPED);
            }
        }

        for(SeatContract contract : List.copyOf(world.seatContracts()))
            if(coversNextSeason(contract, upcoming) && contract.hasReleaseClause() && world.underperformed(contract.getDriverId(), closed)
                    && !world.playerRuns(StaffArea.CONTRACTS, world.team(contract.getTeamId()).getOrganizationId())
                    && rules.releaseClauseUseChance() > 0 && dice.chance(rules.releaseClauseUseChance()))
                world.terminateContract(contract.getId(), ContractEndReason.RELEASE_CLAUSE);
    }

    // Step 7: teams decide on drivers whose contracts expired with the season, and drivers may refuse
    public List<SeatContract> reSign(World world){
        requireStep(world, 7);
        return world.withSteadyExpectations(() -> reSignNow(world));   // 1.3.1: expected positions worked out once
    }

    private List<SeatContract> reSignNow(World world){
        Season season = world.currentSeason().get();
        int closed = season.getYear();
        int upcoming = closed + 1;
        ContractRules rules = world.getRules().contracts();
        List<SeatContract> signed = new ArrayList<>();
        java.util.Set<Long> replaced = new OfferEngine(dice).moveWithin(world);   // 2.0: their own drivers first
        for(SeatContract expiring : List.copyOf(world.seatContracts())){
            if(expiring.isTerminated() || expiring.getEndSeason() != closed)
                continue;
            Driver driver = world.driver(expiring.getDriverId());
            Team team = world.team(expiring.getTeamId());
            ContractType type = expiring.getType();
            if(world.playerRuns(StaffArea.CONTRACTS, team.getOrganizationId()) || (type == ContractType.RACE && replaced.contains(driver.getId())))
                continue;
            if(world.offerRefusal(driver.getId()).filter(io.rollingstart.OfferRefusal::offseason).isPresent())
                continue;   // 2.0: turned an offer down a moment ago
            if(type == ContractType.ENDURANCE)
                continue;   // endurance seats are signed afresh in the secondary market each year
            if(driver.getStatus() == DriverStatus.RETIRED || team.getStatus() != TeamStatus.ACTIVE)
                continue;
            if(!world.openToGender(driver.getId(), team.getSeriesId()))
                continue;
            if(type == ContractType.RACE && (world.isBarred(driver.getId(), team.getSeriesId()) || !world.mayRaceIn(driver.getId(), team.getSeriesId())))
                continue;
            if(alreadySigned(world, driver.getId(), type, upcoming) || !hasRoom(world, team, type, upcoming))
                continue;
            if(!reserveRulesAllow(world, driver.getId(), team, type, upcoming))
                continue;
            if(!dice.chance(teamWillingness(world, season, driver, team, type, rules)))
                continue;
            double refusal = driverRefusal(world, season, driver, team, rules);
            if(refusal > 0 && dice.chance(refusal))
                continue;
            int seasons = type == ContractType.RACE ? raceLength(world, driver, upcoming, dice) : world.getRules().career().reserveContractSeasons();
            boolean clause = type == ContractType.RACE && dice.chance(releaseClauseChance(world, driver, team));
            long salary = type == ContractType.RACE ? reSignOffer(world, driver.getId(), team) : MarketEngine.reserveSalary(world, driver.getId(), team);
            List<Long> salaries = new ArrayList<>();
            for(int i = 0; i < seasons; i++)
                salaries.add(salary);
            signed.add(world.addSeatContract(driver.getId(), team.getId(), type, upcoming + seasons - 1, salaries, false, clause, Optional.empty()));
        }
        return List.copyOf(signed);
    }

    // Step 12: academy members with a tier-1 seat at their organization's own team graduate
    public List<AcademyContract> graduate(World world){
        requireStep(world, 12);
        List<AcademyContract> graduates = new ArrayList<>();
        for(AcademyContract place : List.copyOf(world.academyContracts()))
            if(world.canGraduate(place.getId())){
                world.exitAcademy(place.getId(), AcademyExitReason.GRADUATED);
                graduates.add(place);
            }
        return List.copyOf(graduates);
    }

    // Base, results against expectations, rating against the series' average driver, age
    private double teamWillingness(World world, Season season, Driver driver, Team team, ContractType type, ContractRules rules){
        double chance = type == ContractType.RESERVE ? rules.reserveReSignBase() : rules.reSignBase();
        if(type == ContractType.RACE){
            OptionalInt places = world.placesVersusExpected(driver.getId(), season.getYear());
            if(places.isPresent())
                chance += Math.max(-rules.reSignResultsCap(), Math.min(rules.reSignResultsCap(), places.getAsInt() * rules.reSignPerPlace()));
        }
        OptionalDouble average = averageDriverRating(world, season, team.getSeriesId());
        if(average.isPresent())
            chance += driver.getRating() >= average.getAsDouble() ? rules.reSignRatingAdjust() : -rules.reSignRatingAdjust();
        int age = driver.ageAtThisTime(season.getYear());
        if(age > rules.reSignAgePenaltyFrom())
            chance -= (age - rules.reSignAgePenaltyFrom()) * rules.reSignAgePenalty();
        return Math.max(rules.reSignMin(), Math.min(rules.reSignMax(), chance));
    }

    // Base, plus outgrowing a lower-tier team, plus an academy place elsewhere, plus a slow car for a good driver
    private double driverRefusal(World world, Season season, Driver driver, Team team, ContractRules rules){
        double chance = rules.refuseBase();
        if(outgrewLowerTier(world, season, driver.getId(), rules.outgrownTopPlaces()))
            chance += rules.refuseOutgrown();
        Series series = world.series(team.getSeriesId());
        boolean otherAcademy = world.academyOf(driver.getId(), season.getYear() + 1).filter(a -> a.getOrganizationId() != team.getOrganizationId()).isPresent();
        if(otherAcademy && !series.isTopTier())
            chance += rules.refuseOtherAcademy();
        if(rules.refuseWeakTeam() > 0){   // 1.3.1: a better-than-average driver leaves a slow car
            OptionalDouble average = averageDriverRating(world, season, series.getId());
            if(average.isPresent() && driver.getRating() > average.getAsDouble()){
                double strength = MarketEngine.carStrength(world, team);
                double best = world.activeTeamsIn(series.getId()).stream().mapToDouble(t -> MarketEngine.carStrength(world, t)).max().orElse(strength);
                chance += rules.refuseWeakTeam() * Math.min(1.0, Math.max(0, best - strength) / rules.weakTeamGap());
            }
        }
        return Math.min(1.0, chance);
    }

    // The driver's ask if the organization can spend it, keeping the minimum for its other open seats; never below the minimum
    private static long reSignOffer(World world, long driverId, Team team){
        long ask = FinanceEngine.bid(world, driverId, team.getId());
        long minimum = world.minimumSalary(team.getId());
        int openSeats = 0;
        for(Team t : world.activeTeamsOf(team.getOrganizationId()))
            openSeats += world.openRaceSeats(t.getId());
        long available = FinanceEngine.spendingLimit(world, team.getOrganizationId()) - (long) Math.max(0, openSeats - 1) * minimum;
        return Math.max(minimum, Math.min(ask, available));
    }

    // Race contract length: the age band's range, plus a season for high potential
    static int raceLength(World world, Driver driver, int upcoming, DiceRoller dice){
        ContractRules rules = world.getRules().contracts();
        int age = driver.ageAtThisTime(upcoming);
        var band = rules.lengthBand(age);
        int seasons = band.minSeasons() + (band.maxSeasons() > band.minSeasons() ? dice.roll(band.maxSeasons() - band.minSeasons() + 1) - 1 : 0);
        double potential = world.getRules().progression().potential(age, driver.isProdigy());
        if((driver.isProdigy() && potential > 0) || potential >= rules.highPotential())
            seasons += rules.potentialBonusSeasons();
        CareerRules career = world.getRules().career();
        return Math.max(career.minRaceContractSeasons(), Math.min(career.maxRaceContractSeasons(), seasons));
    }

    // Higher when the driver is rated well below the team's best driver (last season's or next season's)
    static double releaseClauseChance(World world, Driver driver, Team team){
        ContractRules rules = world.getRules().contracts();
        int year = world.signingYear();
        java.util.Set<Long> teammates = new java.util.HashSet<>(world.raceDriversOf(team.getId(), year - 1, 1));
        teammates.addAll(world.raceDriversOf(team.getId(), year, world.signingRound()));
        teammates.remove(driver.getId());
        double best = teammates.stream().mapToDouble(id -> world.driver(id).getRating()).max().orElse(driver.getRating());
        return best - driver.getRating() >= rules.releaseClauseGap() - 1e-9 ? rules.releaseClauseBelowBestChance() : rules.releaseClauseChance();
    }

    // Average current rating of the drivers in the series' final table
    private static OptionalDouble averageDriverRating(World world, Season season, long seriesId){
        if(!season.getCalendars().containsKey(seriesId))
            return OptionalDouble.empty();
        return season.finalStandings(seriesId).get().drivers().stream().mapToDouble(s -> world.driver(s.id()).getRating()).average();
    }

    private static boolean outgrewLowerTier(World world, Season season, long driverId, int topPlaces){
        for(long seriesId : season.getCalendars().keySet()){
            if(world.series(seriesId).isTopTier())
                continue;
            int position = world.resultPosition(driverId, season.getYear(), seriesId);   // regular season for a series with playoffs
            if(position > 0 && position <= topPlaces)
                return true;
        }
        return false;
    }

    private static boolean noSeatLongEnough(World world, AcademyContract place, int closed, int needed){
        if(closed - needed + 1 < place.getJoinedSeason())
            return false;
        for(int year = closed - needed + 1; year <= closed; year++)
            if(world.hadRaceSeat(place.getDriverId(), year))
                return false;
        return true;
    }

    private static boolean coversNextSeason(SeatContract contract, int upcoming){
        return !contract.isTerminated() && contract.getEndSeason() >= upcoming;
    }

    private static boolean alreadySigned(World world, long driverId, ContractType type, int upcoming){
        return type == ContractType.RACE ? world.raceContractOf(driverId, upcoming, 1).isPresent() : world.reserveContractOf(driverId, upcoming, 1).isPresent();
    }

    // A re-signing must fit the driver's other deal for next season (see World.reserveAllowed)
    private static boolean reserveRulesAllow(World world, long driverId, Team team, ContractType type, int upcoming){
        if(type == ContractType.RACE)
            return world.reserveDealsAllow(driverId, team.getId(), upcoming, 1);
        return world.raceContractOf(driverId, upcoming, 1).map(c -> world.reserveAllowed(team.getId(), c.getTeamId())).orElse(true);
    }

    private static boolean hasRoom(World world, Team team, ContractType type, int upcoming){
        return type == ContractType.RACE
            ? world.raceDriversOf(team.getId(), upcoming, 1).size() < world.series(team.getSeriesId()).seatsPerTeam()
            : world.reservesOf(team.getId(), upcoming, 1).size() < world.getRules().career().maxReservesPerTeam();
    }

    private static void requireStep(World world, int step){
        if(world.offseasonStep() != step)
            throw new IllegalStateException("This runs in offseason step " + step + (world.offseasonStep() > 0 ? "; the offseason is at step " + world.offseasonStep() : ""));
    }
}
