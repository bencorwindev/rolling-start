package io.rollingstart.engine;

import io.rollingstart.CarRules;
import io.rollingstart.DiceRoller;
import io.rollingstart.Powertrain;
import io.rollingstart.PowertrainFinances;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// 2.0: who builds powertrains in each series and who buys them, settled once the next
// season's teams are known (a new career's starting field, or the end of offseason step 4).
// Every series that isn't spec has an independent supplier with an average powertrain;
// organizations racing there may build their own and sell it to the other teams.
public final class PowertrainEngine {
    private final DiceRoller dice;

    public PowertrainEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    public void arrange(World world){
        for(Series series : world.allSeries())
            if(!series.isSpec() && !world.activeTeamsIn(series.getId()).isEmpty())
                arrange(world, series);
    }

    // Only the series with a team left without a powertrain, or with the wrong kind
    public void fillGaps(World world){
        for(Series series : world.allSeries())
            if(!series.isSpec() && (world.activeTeamsIn(series.getId()).stream().anyMatch(t -> t.getPowertrainId().isEmpty())
                    || world.activePowertrainsIn(series.getId()).stream().anyMatch(p -> p.isElectric() != series.isElectric())))
                arrange(world, series);
    }

    private void arrange(World world, Series series){
        CarRules rules = world.getRules().car();
        double center = world.getRules().progression().teamCenter();
        boolean first = world.powertrainsOf(series.getId()).isEmpty();
        List<Team> teams = world.activeTeamsIn(series.getId());
        Set<Long> owners = new LinkedHashSet<>();
        teams.forEach(t -> owners.add(t.getOrganizationId()));

        // Makers that left the series stop; a switch to or from electric starts everyone afresh
        List<Long> startingOver = new ArrayList<>();
        for(Powertrain p : world.activePowertrainsIn(series.getId())){
            boolean gone = !p.isIndependent() && !owners.contains(p.getOrganizationId().get());
            boolean wrongKind = p.isElectric() != series.isElectric();
            if(gone || wrongKind)
                world.retirePowertrain(p.getId());
            if(wrongKind && !gone && !p.isIndependent() && canAfford(world, p.getOrganizationId().get()))
                startingOver.add(p.getOrganizationId().get());
        }
        if(world.activePowertrainsIn(series.getId()).stream().noneMatch(Powertrain::isIndependent))
            world.addPowertrain(series.getId(), null, center, center);
        for(long organization : startingOver)
            build(world, series, organization, rules, center);

        int target = Math.min(rules.maxMakers(), teams.size() / rules.teamsPerMaker());
        if(first)
            while(makers(world, series).size() < target && addMaker(world, series, owners, Set.of(), rules, center));
        else{
            Set<Long> stopped = new LinkedHashSet<>();
            List<Powertrain> makers = makers(world, series);
            for(Powertrain p : makers){
                long organization = p.getOrganizationId().get();
                if(world.playerRuns(StaffArea.SPENDING, organization))
                    continue;   // they decide later, before the season
                double chance = (makers.size() > 1 ? rules.quitChance() : 0) + (canAfford(world, organization) ? 0 : rules.quitInDebt())
                    + (idle(world, p, rules.idleSeasons()) ? rules.quitIdle() : 0);
                if(chance > 0 && dice.chance(Math.min(1, chance))){
                    world.retirePowertrain(p.getId());
                    stopped.add(organization);
                }
            }
            if(makers(world, series).size() < target && rules.newMakerChance() > 0 && dice.chance(rules.newMakerChance()))
                addMaker(world, series, owners, stopped, rules, center);   // nobody stops and starts in one offseason
        }
        supply(world, series, rules, center, true);
    }

    // ---------------------------------------------------------------- the player's own choice (2.0)

    // Who could supply another of the series' teams, and who already does
    public static List<Powertrain> suppliersFor(World world, Series series, long organizationId){
        List<Powertrain> available = world.activePowertrainsIn(series.getId());
        int capacity = capacity(world, series, available.size());
        List<Team> teams = world.activeTeamsIn(series.getId());
        int needed = (int) teams.stream().filter(t -> t.getOrganizationId() == organizationId).count();
        return available.stream().filter(p -> p.isIndependent() || (p.getOrganizationId().get() != organizationId
            && (teams.stream().anyMatch(t -> t.getOrganizationId() == organizationId && t.getPowertrainId().filter(id -> id == p.getId()).isPresent())
                || teams.stream().filter(t -> t.getPowertrainId().filter(id -> id == p.getId()).isPresent()).count() + needed <= capacity))).toList();
    }

    // Their teams race a new powertrain of their own
    public Powertrain startBuilding(World world, Series series, long organizationId){
        build(world, series, organizationId, world.getRules().car(), world.getRules().progression().teamCenter());
        Powertrain built = world.activePowertrainsIn(series.getId()).stream().filter(p -> p.getOrganizationId().filter(o -> o == organizationId).isPresent()).findFirst().get();
        world.activeTeamsIn(series.getId()).stream().filter(t -> t.getOrganizationId() == organizationId).forEach(t -> world.supplyTeam(t.getId(), built.getId()));
        return built;
    }

    // Their teams buy this one; if they built their own it stops, and its customers look elsewhere
    public void buyFrom(World world, Series series, long organizationId, long powertrainId){
        if(suppliersFor(world, series, organizationId).stream().noneMatch(p -> p.getId() == powertrainId))
            throw new IllegalStateException("That supplier can't take another team in " + series.getName());
        world.activeTeamsIn(series.getId()).stream().filter(t -> t.getOrganizationId() == organizationId).forEach(t -> world.supplyTeam(t.getId(), powertrainId));
        world.activePowertrainsIn(series.getId()).stream().filter(p -> p.getOrganizationId().filter(o -> o == organizationId).isPresent()).findFirst().ifPresent(p -> {
            world.retirePowertrain(p.getId());
            supply(world, series, world.getRules().car(), world.getRules().progression().teamCenter(), false);
        });
    }
    private static int capacity(World world, Series series, int suppliers){
        return (int) Math.ceil((double) world.activeTeamsIn(series.getId()).size() / suppliers) + 1;
    }

    private static List<Powertrain> makers(World world, Series series){
        return world.activePowertrainsIn(series.getId()).stream().filter(p -> !p.isIndependent()).toList();
    }

    private static boolean canAfford(World world, long organizationId){
        return world.organization(organizationId).getBalance() >= 0;
    }

    // True if the powertrain has been raced for `seasons` seasons and had no customer in the last that many
    private static boolean idle(World world, Powertrain powertrain, int seasons){
        List<PowertrainFinances> history = world.financesOf(powertrain.getOrganizationId().get()).stream().flatMap(f -> f.powertrains().stream())
            .filter(f -> f.powertrainId() == powertrain.getId()).toList();
        return history.size() >= seasons && history.subList(history.size() - seasons, history.size()).stream().allMatch(f -> f.customers() == 0);
    }

    // Organizations out of debt, likelier the stronger their team and the bigger a spender they
    // are; false if nobody is left to build
    private boolean addMaker(World world, Series series, Set<Long> owners, Set<Long> excluded, CarRules rules, double center){
        Set<Long> building = new LinkedHashSet<>(excluded);
        makers(world, series).forEach(p -> building.add(p.getOrganizationId().get()));
        List<Long> candidates = owners.stream().filter(o -> !building.contains(o) && canAfford(world, o) && !world.playerRuns(StaffArea.SPENDING, o)).toList();
        if(candidates.isEmpty())
            return false;
        List<Integer> weights = candidates.stream().map(o -> {
            double best = world.activeTeamsIn(series.getId()).stream().filter(t -> t.getOrganizationId() == o).mapToDouble(Team::getRating).max().orElse(0.5);
            return (int) Math.max(1, Math.round(best * best * best * 100 * world.getRules().finance().payShare(world.organization(o).getManagementStyle())));
        }).toList();
        build(world, series, candidates.get(Weighted.pick(dice, weights)), rules, center);
        return true;
    }

    private void build(World world, Series series, long organization, CarRules rules, double center){
        world.addPowertrain(series.getId(), organization, Weighted.clustered(dice, center, rules.newPowertrainSpread()), Weighted.clustered(dice, center, rules.newPowertrainSpread()));
    }

    // Makers run their own; everyone else keeps a supplier until it stops or they look around.
    // Good powertrains sell best, up to the teams each supplier has capacity for.
    private void supply(World world, Series series, CarRules rules, double center, boolean lookAround){
        List<Powertrain> available = world.activePowertrainsIn(series.getId());
        Map<Long, Powertrain> own = new HashMap<>();
        Map<Long, Integer> customers = new HashMap<>();
        for(Powertrain p : available){
            p.getOrganizationId().ifPresent(o -> own.put(o, p));
            customers.put(p.getId(), 0);
        }
        List<Team> buyers = new ArrayList<>();
        for(Team team : world.activeTeamsIn(series.getId())){
            Powertrain mine = own.get(team.getOrganizationId());
            if(mine != null){
                world.supplyTeam(team.getId(), mine.getId());
                customers.merge(mine.getId(), 1, Integer::sum);
            }
            else if(team.getPowertrainId().filter(customers::containsKey).isPresent() && !(lookAround && rules.switchChance() > 0 && !world.playerRuns(StaffArea.SPENDING, team.getOrganizationId()) && dice.chance(rules.switchChance())))
                customers.merge(team.getPowertrainId().get(), 1, Integer::sum);
            else
                buyers.add(team);
        }
        int capacity = capacity(world, series, available.size());
        for(Team team : buyers){
            List<Powertrain> choices = available.stream().filter(p -> p.isIndependent() || customers.get(p.getId()) < capacity).toList();
            List<Integer> weights = choices.stream().map(p ->
                (int) Math.max(1, Math.round(100 * Math.exp((p.getPerformance() - center) + 0.5 * (p.getReliability() - center))))).toList();
            Powertrain chosen = choices.get(Weighted.pick(dice, weights));
            world.supplyTeam(team.getId(), chosen.getId());
            customers.merge(chosen.getId(), 1, Integer::sum);
        }
    }
}
