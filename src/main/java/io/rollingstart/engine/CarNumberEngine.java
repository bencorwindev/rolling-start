package io.rollingstart.engine;

import io.rollingstart.CarNumber;
import io.rollingstart.DiceRoller;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

// Gives every race driver without a number one for their series: before a season
// (setup or offseason step 12) or after a mid-season signing. Defending tier-1
// champions go first and take number 1 with the Rules' chance; then drivers who
// raced under their own number in the same series last season keep it; then
// everyone else in ID order keeps their own number if it's free, or draws a free one.
public final class CarNumberEngine {
    private final DiceRoller dice;

    public CarNumberEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    public List<CarNumber> assign(World world){
        int year = world.signingYear();
        List<Long> needing = new ArrayList<>(world.driversNeedingCarNumbers());
        java.util.Map<Long, Integer> order = new java.util.HashMap<>();   // 1.3.1: worked out once per driver, not per comparison
        for(long d : needing)
            order.put(d, world.isDefendingChampion(d) ? 0 : incumbent(world, d, year) ? 1 : 2);
        needing.sort(Comparator.comparingInt((Long d) -> order.get(d)).thenComparingLong(d -> d));
        double numberOne = world.getRules().carNumbers().numberOneChance();
        List<CarNumber> assigned = new ArrayList<>();
        for(long driverId : needing){
            List<Integer> allowed = new ArrayList<>(world.allowedCarNumbers(driverId));
            if(allowed.contains(1)){
                if(numberOne > 0 && dice.chance(numberOne)){
                    assigned.add(world.assignCarNumber(driverId, 1));
                    continue;
                }
                allowed.remove(Integer.valueOf(1));
            }
            OptionalInt own = world.personalNumber(driverId);
            if(allowed.isEmpty())   // 1.3.1: say so rather than fail to draw
                throw new IllegalStateException("Driver " + driverId + " has no free car number left in their series");
            int number = own.isPresent() && allowed.contains(own.getAsInt()) ? own.getAsInt() : draw(allowed);
            assigned.add(world.assignCarNumber(driverId, number));
        }
        return List.copyOf(assigned);
    }

    // 1.3.1: a free number from the lowest hundred that has any, so 2-99 go before 100-199
    private int draw(List<Integer> allowed){
        int hundred = allowed.stream().mapToInt(n -> n / 100).min().getAsInt();
        List<Integer> lowest = allowed.stream().filter(n -> n / 100 == hundred).toList();
        return lowest.get(dice.draw(lowest.size()));
    }

    // Raced under their own number in this series last season
    private static boolean incumbent(World world, long driverId, int year){
        OptionalInt own = world.personalNumber(driverId);
        if(own.isEmpty())
            return false;
        return world.carNumbers().stream().anyMatch(n -> n.getDriverId() == driverId && n.getSeason() == year - 1 && n.getNumber() == own.getAsInt()
            && world.raceContractOf(driverId, year, world.signingRound()).map(c -> world.team(c.getTeamId()).getSeriesId() == n.getSeriesId()).orElse(false));
    }
}
