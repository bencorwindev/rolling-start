package io.rollingstart.engine;

import io.rollingstart.ContractEndReason;
import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.MidSeasonRules;
import io.rollingstart.Replacements;
import io.rollingstart.SeatContract;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// Mid-season drops and permanent replacements, before each round (ahead of
// injuries and lineups). Teams are checked in ID order; each at-risk driver (see
// World.atRiskOfDrop) is rolled for in contract ID order until one is dropped.
// The vacancy is filled from World.replacementCandidates: the best reserve or
// academy driver (exact rating ties drawn), else the free agent or lower-tier
// driver the team values most. Signing a lower-tier driver promotes them, and
// their old team fills its seat the same way; with nobody left the seat stays empty.
// Contracts are rolled as in the market, with this season counting as the first.
public final class MidSeasonMarket {
    private final DiceRoller dice;
    private final MarketEngine market;
    private final FinanceEngine finance;
    private final CarNumberEngine numbers;

    public MidSeasonMarket(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.market = new MarketEngine(dice);
        this.finance = new FinanceEngine(dice);
        this.numbers = new CarNumberEngine(dice);
    }

    // Rolls drops and fills every seat they open; returns the contracts signed
    public List<SeatContract> dropsAndReplacements(World world){
        if(world.phase() != World.Phase.IN_SEASON)
            throw new IllegalStateException("Drops happen during a season");
        int year = world.currentSeason().get().getYear();
        int round = world.completedRounds() + 1;
        MidSeasonRules rules = world.getRules().midSeason();
        List<SeatContract> signed = new ArrayList<>();
        for(Team team : List.copyOf(world.teams())){
            if(team.getStatus() != io.rollingstart.TeamStatus.ACTIVE || world.droppedThisSeason(team.getId()))
                continue;
            io.rollingstart.Season season = world.currentSeason().get();
            if(season.trackFor(team.getSeriesId(), round).isEmpty())
                continue;   // only before the team's own races
            if(world.playerRuns(io.rollingstart.StaffArea.DROPS, team.getOrganizationId()))
                continue;   // 2.0: the owner's decision
            List<SeatContract> atRisk = world.contractsOfTeam(team.getId()).stream()
                .filter(c -> c.isActiveIn(year, round) && world.atRiskOfDrop(c.getId())).toList();
            if(atRisk.isEmpty())
                continue;
            double chance = rules.dropChancePerRace(season.raceCount(team.getSeriesId())) * (hasPipeline(world, team) ? 1 : rules.noPipelineFactor());
            for(SeatContract contract : atRisk)
                if(chance > 0 && dice.chance(chance)){
                    world.terminateContract(contract.getId(), ContractEndReason.DROPPED);
                    signed.addAll(fillSeats(world, team.getId()));
                    break;
                }
        }
        return List.copyOf(signed);
    }

    // A reserve or academy driver who could step in
    private static boolean hasPipeline(World world, Team team){
        return world.replacementCandidates(team.getId())
            .filter(r -> r.source() == Replacements.Source.RESERVE || r.source() == Replacements.Source.ACADEMY).isPresent();
    }

    // 2.0: the owner drops a driver and picks who takes the seat, from whoever the rules let them
    // sign first (World.replacementCandidates); null leaves it to their staff
    public List<SeatContract> drop(World world, long contractId, Long replacement){
        SeatContract contract = world.seatContract(contractId);
        long teamId = contract.getTeamId();
        if(!world.playerRuns(io.rollingstart.StaffArea.DROPS, world.team(teamId).getOrganizationId()))
            throw new IllegalStateException("Your staff decide this; take it over first");
        if(replacement != null && world.replacementCandidates(teamId).filter(r -> r.drivers().contains(replacement)).isEmpty())
            throw new IllegalArgumentException(world.driver(replacement).getName() + " can't take that seat");
        world.terminateContract(contractId, ContractEndReason.DROPPED);
        List<SeatContract> signed = new ArrayList<>();
        if(replacement != null){
            int year = world.currentSeason().get().getYear();
            Optional<Long> oldTeam = world.raceContractOf(replacement, year, world.completedRounds() + 1).map(SeatContract::getTeamId);
            signed.add(sign(world, replacement, world.team(teamId), year));
            if(oldTeam.isPresent())
                signed.addAll(fillSeats(world, oldTeam.get()));
        }
        signed.addAll(fillSeats(world, teamId));
        return List.copyOf(signed);
    }

    // Fills the team's open seats, then the seats left by anyone promoted into them
    public List<SeatContract> fillSeats(World world, long teamId){
        int year = world.currentSeason().get().getYear();
        int round = world.completedRounds() + 1;
        List<SeatContract> signed = new ArrayList<>();
        Deque<Long> vacancies = new ArrayDeque<>(List.of(teamId));
        while(!vacancies.isEmpty()){
            long vacancy = vacancies.poll();
            while(world.openRaceSeats(vacancy) > 0){
                Optional<Replacements> candidates = world.replacementCandidates(vacancy);
                if(candidates.isEmpty())
                    break;
                long driverId = pick(world, world.team(vacancy), candidates.get());
                Optional<Long> oldTeam = world.raceContractOf(driverId, year, round).map(SeatContract::getTeamId);
                signed.add(sign(world, driverId, world.team(vacancy), year));
                oldTeam.ifPresent(vacancies::add);
            }
        }
        numbers.assign(world);
        return signed;
    }

    private long pick(World world, Team team, Replacements candidates){
        List<Long> drivers = candidates.drivers();
        if(candidates.source() == Replacements.Source.RESERVE || candidates.source() == Replacements.Source.ACADEMY)
            return drivers.size() == 1 ? drivers.get(0) : drivers.get(dice.draw(drivers.size()));
        return drivers.stream().max(Comparator.comparingDouble((Long d) -> market.teamValue(world, team, d)).thenComparing(Comparator.reverseOrder())).get();
    }

    private SeatContract sign(World world, long driverId, Team team, int year){
        Driver driver = world.driver(driverId);
        long ask = FinanceEngine.salaryAsk(world, driverId, team.getId());
        long minimum = world.minimumSalary(team.getId());
        long salary = Math.max(minimum, Math.min(FinanceEngine.bid(world, driverId, team.getId()), FinanceEngine.spendingLimit(world, team.getOrganizationId())));
        int seasons = world.signedAhead(driverId, year) || world.openSeatsNextSeason(team.getId()) <= 0 ? 1
            : ContractEngine.raceLength(world, driver, year, dice);   // 2.0: only to the end of the season when they, or the seat, are already spoken for
        boolean clause = dice.chance(ContractEngine.releaseClauseChance(world, driver, team));
        boolean payDriver = finance.rollPayDriver(world, team.getId());
        Optional<SeatContract.Subsidy> subsidy = MarketEngine.subsidy(world, driverId, team, salary, ask, seasons);
        return world.addSeatContract(driverId, team.getId(), io.rollingstart.ContractType.RACE, year + seasons - 1, MarketEngine.salaries(salary, subsidy, seasons), payDriver, clause, subsidy);
    }
}
