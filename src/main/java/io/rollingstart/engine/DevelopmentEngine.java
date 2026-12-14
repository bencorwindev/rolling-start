package io.rollingstart.engine;

import io.rollingstart.CarParts;
import io.rollingstart.Development;
import io.rollingstart.DevelopmentArea;
import io.rollingstart.DiceRoller;
import io.rollingstart.Organization;
import io.rollingstart.Powertrain;
import io.rollingstart.Series;
import io.rollingstart.SpendingRules;
import io.rollingstart.StaffArea;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

// 2.0, Organization mode: every organization spends on its cars, pit crews, facilities and
// powertrains once everyone is signed, before the season starts (offseason step 12). See
// SpendingRules for what money buys. The commissioner's game has none of this.
public final class DevelopmentEngine {
    // What the player spends: by team and area, and by series what to do about a powertrain
    public record Plan(Map<Long, Map<DevelopmentArea, Long>> teams, Map<Long, Choice> powertrains){
        public static final Plan NOTHING = new Plan(Map.of(), Map.of());
    }
    // supplierId: whose to buy, null to build their own, with `amount` spent on improving it
    public record Choice(Long supplierId, long amount){}

    private static final Map<DevelopmentArea, Double> WEIGHTS = new EnumMap<>(Map.of(DevelopmentArea.AERODYNAMICS, 0.25, DevelopmentArea.CHASSIS, 0.25,
        DevelopmentArea.RELIABILITY, 0.15, DevelopmentArea.PIT_CREW, 0.1, DevelopmentArea.FACILITIES, 0.1, DevelopmentArea.POWERTRAIN, 0.25));

    private final DiceRoller dice;

    public DevelopmentEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    // What a team in a series can spend on: a spec series' cars are all alike
    public static List<DevelopmentArea> areas(Series series){
        List<DevelopmentArea> areas = new ArrayList<>();
        if(!series.isSpec())
            areas.addAll(List.of(DevelopmentArea.AERODYNAMICS, DevelopmentArea.CHASSIS, DevelopmentArea.RELIABILITY));
        if(series.getTyres().isPresent())
            areas.add(DevelopmentArea.PIT_CREW);
        areas.add(DevelopmentArea.FACILITIES);
        return areas;
    }

    // The most an organization can spend: what it has now. Salaries are paid from next season's income.
    public static long available(World world, long organizationId){
        return Math.max(0, world.organization(organizationId).getBalance());
    }

    // `plan` is the player's, used only if they run spending
    public void develop(World world, Plan plan){
        if(world.player().isEmpty())
            return;
        if(world.development().isDone())
            throw new IllegalStateException("Next season's cars are already built");
        Long own = world.playerOrganization().filter(o -> world.playerRuns(StaffArea.SPENDING, o.getId())).map(Organization::getId).orElse(null);
        if(own != null){
            check(world, own, plan);
            choosePowertrains(world, own, plan);
        }
        Map<Long, Map<DevelopmentArea, Long>> teams = new LinkedHashMap<>();
        Map<Long, Long> powertrains = new LinkedHashMap<>();
        for(Organization organization : world.organizations())
            if(organization.isActive() && (own == null || organization.getId() != own))
                staffPlan(world, organization, teams, powertrains);
        if(own != null){
            plan.teams().forEach((t, amounts) -> teams.put(t, amounts));
            plan.powertrains().forEach((s, choice) -> {
                if(choice.supplierId() == null && choice.amount() > 0)
                    powertrains.put(builtBy(world, s, own).getId(), choice.amount());
            });
        }
        pay(world, teams, powertrains);
        for(Series series : world.allSeries())
            developSeries(world, series, teams, powertrains);
        world.development().done();
    }

    private static void check(World world, long own, Plan plan){
        long total = 0;
        for(var team : plan.teams().entrySet()){
            Team t = world.team(team.getKey());
            if(world.activeTeamsOf(own).stream().noneMatch(a -> a.getId() == t.getId()))
                throw new IllegalArgumentException(t.getName() + " isn't your team");
            for(var amount : team.getValue().entrySet()){
                if(amount.getValue() == null || amount.getValue() < 0)
                    throw new IllegalArgumentException("Amounts can't be negative");
                if(!areas(world.series(t.getSeriesId())).contains(amount.getKey()))
                    throw new IllegalArgumentException(t.getName() + " can't spend on " + amount.getKey().getDisplayName().toLowerCase(java.util.Locale.ROOT));
                total = Math.addExact(total, amount.getValue());
            }
        }
        for(var choice : plan.powertrains().entrySet()){
            Series series = world.series(choice.getKey());
            if(series.isSpec() || world.activeTeamsIn(series.getId()).stream().noneMatch(t -> t.getOrganizationId() == own))
                throw new IllegalArgumentException("You don't choose a powertrain in " + series.getName());
            if(choice.getValue().amount() < 0 || (choice.getValue().supplierId() != null && choice.getValue().amount() > 0))
                throw new IllegalArgumentException("You can only improve a powertrain you build");
            if(choice.getValue().supplierId() != null && PowertrainEngine.suppliersFor(world, series, own).stream().noneMatch(p -> p.getId() == choice.getValue().supplierId()))
                throw new IllegalArgumentException("That supplier can't take another team in " + series.getName());
            total = Math.addExact(total, choice.getValue().amount());
        }
        if(total > available(world, own))
            throw new IllegalArgumentException("You have $" + available(world, own) + " to spend");
    }

    private void choosePowertrains(World world, long own, Plan plan){
        PowertrainEngine engine = new PowertrainEngine(dice);
        plan.powertrains().forEach((seriesId, choice) -> {
            Series series = world.series(seriesId);
            if(choice.supplierId() != null)
                engine.buyFrom(world, series, own, choice.supplierId());
            else if(builtBy(world, seriesId, own) == null)
                engine.startBuilding(world, series, own);
        });
    }

    public static Powertrain builtBy(World world, long seriesId, long organizationId){
        return world.activePowertrainsIn(seriesId).stream().filter(p -> p.getOrganizationId().filter(o -> o == organizationId).isPresent()).findFirst().orElse(null);
    }

    // Staff spread what their style allows over the teams by the size of their series, then over the areas
    private void staffPlan(World world, Organization organization, Map<Long, Map<DevelopmentArea, Long>> teams, Map<Long, Long> powertrains){
        SpendingRules rules = world.getRules().spending();
        long threshold = world.organizationDebtThreshold(organization.getId()), balance = organization.getBalance();
        double budget = Math.min(rules.mostPerTeam() * threshold, (balance - rules.cushion() * threshold) * rules.styleShare(organization.getManagementStyle()));
        if(threshold == 0 || budget < 1000)
            return;
        for(Team team : world.activeTeamsOf(organization.getId())){
            double share = budget * world.debtThreshold(team.getId()) / threshold;
            Map<DevelopmentArea, Long> amounts = new EnumMap<>(DevelopmentArea.class);
            for(DevelopmentArea area : areas(world.series(team.getSeriesId())))
                amounts.put(area, rolled(share * WEIGHTS.get(area)));
            teams.put(team.getId(), amounts);
            Powertrain built = builtBy(world, team.getSeriesId(), organization.getId());
            if(built != null)
                powertrains.merge(built.getId(), rolled(share * WEIGHTS.get(DevelopmentArea.POWERTRAIN)), Math::addExact);
        }
    }
    // A bit more or less than planned, in thousands; every weight together with this stays within the budget's cushion
    private long rolled(double amount){
        return amount < 1 ? 0 : Math.round(amount * dice.between(0.75, 1.25) / 1000) * 1000;
    }

    private static void pay(World world, Map<Long, Map<DevelopmentArea, Long>> teams, Map<Long, Long> powertrains){
        Map<Long, Long> totals = new LinkedHashMap<>();
        teams.forEach((t, amounts) -> totals.merge(world.team(t).getOrganizationId(), amounts.values().stream().mapToLong(a -> a).sum(), Math::addExact));
        powertrains.forEach((p, amount) -> totals.merge(world.powertrain(p).getOrganizationId().get(), amount, Math::addExact));
        totals.forEach((o, amount) -> {
            if(amount > 0)
                world.development().spend(o, amount);
        });
    }

    private void developSeries(World world, Series series, Map<Long, Map<DevelopmentArea, Long>> amounts, Map<Long, Long> powertrainAmounts){
        List<Team> teams = world.activeTeamsIn(series.getId());
        if(teams.isEmpty())
            return;
        SpendingRules rules = world.getRules().spending();
        double center = world.getRules().progression().teamCenter();
        long threshold = world.debtThreshold(teams.get(0).getId());

        if(!series.isSpec()){
            List<Powertrain> made = world.activePowertrainsIn(series.getId());
            Map<Long, Double> gains = new LinkedHashMap<>();
            for(Powertrain p : made)
                gains.put(p.getId(), p.isIndependent() ? 0 : spend(world, null, p.getId(), DevelopmentArea.POWERTRAIN, powertrainAmounts.getOrDefault(p.getId(), 0L), threshold, p.getOrganizationId().get()) * rules.mostGain());
            double average = gains.values().stream().mapToDouble(g -> g).average().orElse(0);
            for(Powertrain p : made)
                if(!p.isIndependent())
                    world.changePowertrain(p.getId(), moved(p.getPerformance(), rules.slip(), center, gains.get(p.getId()) - average), moved(p.getReliability(), rules.slip(), center, gains.get(p.getId()) - average));
        }

        List<DevelopmentArea> areas = areas(series);
        Map<DevelopmentArea, Map<Long, Double>> change = new EnumMap<>(DevelopmentArea.class);
        for(DevelopmentArea area : areas){
            double most = area == DevelopmentArea.FACILITIES ? rules.facilitiesGain() : rules.mostGain();
            Map<Long, Double> gains = new LinkedHashMap<>();
            for(Team t : teams)
                gains.put(t.getId(), most * spend(world, t.getId(), null, area, amounts.getOrDefault(t.getId(), Map.of()).getOrDefault(area, 0L), threshold, t.getOrganizationId()));
            double average = area == DevelopmentArea.FACILITIES ? 0 : gains.values().stream().mapToDouble(g -> g).average().orElse(0);
            gains.replaceAll((t, g) -> g - average);
            change.put(area, gains);
        }
        for(Team t : teams){
            CarParts parts = t.getCarParts();
            if(!series.isSpec())
                world.changeCarParts(t.getId(), new CarParts(moved(parts.aerodynamics(), rules.slip(), center, change.get(DevelopmentArea.AERODYNAMICS).get(t.getId())),
                    moved(parts.chassis(), rules.slip(), center, change.get(DevelopmentArea.CHASSIS).get(t.getId())), moved(parts.reliability(), rules.slip(), center, change.get(DevelopmentArea.RELIABILITY).get(t.getId()))));
            if(change.containsKey(DevelopmentArea.PIT_CREW))
                world.changePitCrew(t.getId(), moved(t.getPitCrew(), rules.slip(), center, change.get(DevelopmentArea.PIT_CREW).get(t.getId())));
            world.development().changeFacilities(t.getId(), moved(t.getFacilities(), rules.facilitiesFade(), center, change.get(DevelopmentArea.FACILITIES).get(t.getId())));
        }
    }

    private static double moved(double part, double slip, double center, double gain){
        return CarParts.clamp(part + slip * (center - part) + gain);
    }

    // What an amount turned out to buy, as a share of the most it could on average; the player's is remembered
    private double spend(World world, Long teamId, Long powertrainId, DevelopmentArea area, long amount, long threshold, long organizationId){
        if(amount < 1)
            return 0;
        SpendingRules rules = world.getRules().spending();
        double roll = dice.between(0, 1);
        Development.Result result = roll < rules.breakthrough() ? Development.Result.BREAKTHROUGH : roll < rules.breakthrough() + rules.gain() ? Development.Result.GAIN : Development.Result.LITTLE;
        double times = switch(result){
            case BREAKTHROUGH -> rules.breakthroughGain();
            case GAIN -> dice.between(rules.gainFrom(), rules.gainTo());
            case LITTLE -> dice.between(0, rules.littleGain());
        };
        if(world.isPlayers(organizationId))
            world.development().record(new Development(world.upcomingYear(), teamId, powertrainId, area, amount, result));
        return times * rules.bought(amount, threshold);
    }
}
