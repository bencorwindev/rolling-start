package io.rollingstart.engine;

import io.rollingstart.Driver;
import io.rollingstart.DiceRoller;
import io.rollingstart.SeatContract;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// A new career's first drivers, during setup: a field of mixed ages large enough
// for every race seat, every tier-1 reserve place and the rookie buffer, then the
// race and reserve markets fill the grids. This is the only way drivers enter a
// new career; afterwards they arrive as rookies in offseason step 8.
public final class StartingField {
    private final DiceRoller dice;
    private final NameGenerator names;

    public StartingField(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    public record Result(List<Driver> drivers, List<SeatContract> raceContracts, List<SeatContract> reserveContracts){}

    public Result generateAndSign(World world){
        if(world.phase() != World.Phase.SETUP)
            throw new IllegalStateException("The starting field is generated during setup");
        if(!world.drivers().isEmpty())
            throw new IllegalStateException("This career already has its drivers");
        if(world.teams().isEmpty())
            throw new IllegalStateException("Add the teams before generating drivers");
        int size = fieldSize(world);
        new PowertrainEngine(dice).arrange(world);   // 2.0: the teams are final, and drivers weigh the cars
        RookieGenerator generator = new RookieGenerator(dice, names);
        var rules = world.getRules().generation();
        List<Driver> drivers = new ArrayList<>();
        int women = womensPlaces(world);   // 2.1
        for(int i = 0; i < size; i++)
            drivers.add(generator.newDriver(world, rules.startingMinAge() + Weighted.pick(dice, rules.startingAgeWeights()), true, i < women));
        MarketEngine market = new MarketEngine(dice);
        List<SeatContract> race = market.raceMarket(world);
        List<SeatContract> reserves = market.reserveMarket(world);
        new EngineerEngine(dice, names).arrange(world);   // 2.0
        new OwnerEngine(dice, names).fillGaps(world);
        return new Result(List.copyOf(drivers), race, reserves);
    }

    // 2.1: the race seats and reserve places only women can have
    private static int womensPlaces(World world){
        return world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE && world.series(t.getSeriesId()).isWomenOnly())
            .mapToInt(t -> world.series(t.getSeriesId()).seatsPerTeam() + (world.series(t.getSeriesId()).isTopTier() ? world.getRules().career().maxReservesPerTeam() : 0)).sum();
    }

    // Race seats + tier-1 reserve places + the rookie buffer
    public static int fieldSize(World world){
        int seats = 0;
        int reservePlaces = 0;
        for(Team team : world.teams())
            if(team.getStatus() == TeamStatus.ACTIVE){
                seats += world.series(team.getSeriesId()).seatsPerTeam();
                if(world.series(team.getSeriesId()).isTopTier())
                    reservePlaces += world.getRules().career().maxReservesPerTeam();
            }
        return seats + reservePlaces + world.getRules().generation().rookieBuffer();
    }
}
