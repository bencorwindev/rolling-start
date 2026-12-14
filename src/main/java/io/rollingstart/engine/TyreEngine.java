package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Discipline;
import io.rollingstart.Nationality;
import io.rollingstart.PitRules;
import io.rollingstart.Series;
import io.rollingstart.TyreSupply;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

// 2.0: finds a series' tyre supplier: one already supplying another series, or a new one named
// from the same name pool as the drivers. A supplier has one to seven slicks, intermediates and
// wet tyres, the same in every series it supplies; their lives suit each series' race length.
public final class TyreEngine {
    // Every slick there is: its life (1 = the medium's) and how many slicks a supplier needs to have it
    private enum Slick {
        HYPERSOFT("Hypersoft", 0.4, 6), ULTRASOFT("Ultrasoft", 0.48, 5), SUPERSOFT("Supersoft", 0.58, 4),
        SOFT("Soft", 0.7, 2), MEDIUM("Medium", 1, 3), HARD("Hard", 1.4, 2), SUPERHARD("Superhard", 1.9, 7);

        private final String label;
        private final double life;
        private final int from;

        Slick(String label, double life, int from){
            this.label = label;
            this.life = life;
            this.from = from;
        }
    }
    private static final String ONLY_SLICK = "Slick";
    private static final double INTERMEDIATE_LIFE = 1, WET_LIFE = 1.2;
    // Longer life costs pace: a step from life a to life b costs this × (1/a - 1/b)
    private static final double MIN_PACE_STEP = 0.0045, MAX_PACE_STEP = 0.0085;

    private final DiceRoller dice;
    private final NameGenerator names;

    public TyreEngine(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    // Switches a series' pit stops on with a supplier (its classes share it)
    public TyreSupply supply(World world, long seriesId){
        return supply(world, seriesId, false);
    }
    // twoTypes: the series asks for two kinds of dry tyre, so the supplier has to have them
    public TyreSupply supply(World world, long seriesId, boolean twoTypes){
        List<TyreSupply> suppliers = suppliers(world).stream().filter(t -> !twoTypes || t.hasTwoKinds()).toList();
        if(!suppliers.isEmpty() && dice.chance(world.getRules().pit().sharedSupplierChance()))
            return fit(world, seriesId, suppliers.get(dice.roll(suppliers.size()) - 1), twoTypes);
        return supplyNew(world, seriesId, 0, twoTypes);
    }

    // A supplier already in the game, picked by name
    public TyreSupply supplyFrom(World world, long seriesId, String supplier){
        return supplyFrom(world, seriesId, supplier, false);
    }
    public TyreSupply supplyFrom(World world, long seriesId, String supplier, boolean twoTypes){
        return fit(world, seriesId, requireSupplier(world, supplier), twoTypes);
    }

    // A new supplier with this many slicks (0: the game's choice)
    public TyreSupply supplyNew(World world, long seriesId, int slicks){
        return supplyNew(world, seriesId, slicks, false);
    }
    public TyreSupply supplyNew(World world, long seriesId, int slicks, boolean twoTypes){
        if(slicks < 0 || slicks > TyreSupply.MAX_SLICKS)
            throw new IllegalArgumentException("A tyre supplier has 1 to " + TyreSupply.MAX_SLICKS + " dry tyres");
        PitRules rules = world.getRules().pit();
        int count = slicks == 0 ? slickCount(rules.newSupplierSlicks()) : slicks;
        if(slicks == 0 && twoTypes)
            count = Math.max(2, count);
        return fit(world, seriesId, newSupplier(count, suppliers(world)), twoTypes);
    }

    public static TyreSupply requireSupplier(World world, String supplier){
        return suppliers(world).stream().filter(t -> t.supplier().equals(supplier)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("There is no tyre supplier called " + supplier));
    }

    // The same supplier brings tyres that suit a new race length
    public TyreSupply refit(World world, long seriesId){
        TyreSupply now = world.series(seriesId).getTyres().orElseThrow();
        return fit(world, seriesId, now, now.twoTypes());
    }

    // Every supplier in the game now, once each
    public static List<TyreSupply> suppliers(World world){
        Map<String, TyreSupply> byName = new LinkedHashMap<>();
        for(Series s : world.allSeries())
            s.getTyres().ifPresent(t -> byName.putIfAbsent(t.supplier(), t));
        return List.copyOf(byName.values());
    }

    // A new supplier's tyres, with lives as shares of the medium's
    private TyreSupply newSupplier(int slicks, List<TyreSupply> others){
        List<TyreSupply.TyreType> types = new ArrayList<>();
        if(slicks == 1)
            types.add(new TyreSupply.TyreType(ONLY_SLICK, 1, 0));
        else {
            double loss = 0, before = 0;
            for(Slick s : Slick.values()){
                if(slicks < s.from)
                    continue;
                if(before > 0)
                    loss += dice.between(MIN_PACE_STEP, MAX_PACE_STEP) * (1 / before - 1 / s.life);
                types.add(new TyreSupply.TyreType(s.label, s.life, Math.round(loss * 10000.0) / 10000.0));
                before = s.life;
            }
        }
        types.add(new TyreSupply.TyreType("Intermediate", INTERMEDIATE_LIFE, 0, 1));
        types.add(new TyreSupply.TyreType("Wet", WET_LIFE, 0, 2));
        return new TyreSupply(newName(others), types);
    }

    private int slickCount(List<Integer> weights){
        int left = dice.roll(weights.stream().mapToInt(Integer::intValue).sum()), count = 0;
        while(left > 0)
            left -= weights.get(count++);
        return count;
    }

    private String newName(List<TyreSupply> others){
        String name = "";
        for(int tries = 0; tries < 50; tries++){
            Nationality country = Nationality.values()[dice.roll(Nationality.values().length) - 1];
            String[] parts = names.name(country, false, dice).split(" ");
            name = parts[parts.length - 1];
            String tried = name;
            if(others.stream().noneMatch(t -> t.supplier().equals(tried)))
                return name;
        }
        return name + " " + (others.size() + 1);
    }

    // The supplier's tyres, lasting as long as this series' races ask for
    private TyreSupply fit(World world, long seriesId, TyreSupply supplier, boolean twoTypes){
        PitRules rules = world.getRules().pit();
        double life = Math.max(rules.newTyreMinKm(), Math.min(rules.newTyreMaxKm(), rules.newTyreLifeShare() * raceKm(world.series(seriesId)))) * dice.between(0.9, 1.1);
        TyreSupply tyres = new TyreSupply(supplier.supplier(), supplier.types().stream()
            .map(t -> new TyreSupply.TyreType(t.name(), Math.round(life * lifeShare(t) * 10.0) / 10.0, t.paceLoss(), t.wetness())).toList(), twoTypes);
        world.changeTyres(seriesId, tyres);
        return tyres;
    }
    private static double lifeShare(TyreSupply.TyreType type){
        if(type.wetness() > 0)
            return type.wetness() == 1 ? INTERMEDIATE_LIFE : WET_LIFE;
        for(Slick s : Slick.values())
            if(s.label.equals(type.name()))
                return s.life;
        return 1;
    }

    // The series' usual race in km (a lap or time length taken at an ordinary track and speed)
    private static double raceKm(Series series){
        return switch(series.getRaceLength().kind()){
            case LAPS -> series.getRaceLength().value() * (series.getDiscipline() == Discipline.KART ? 1.2 : 5.0);
            case TIME -> series.getRaceLength().value() / 60.0 * 190;
            default -> series.getRaceLength().value() / 1000.0;
        };
    }
}
