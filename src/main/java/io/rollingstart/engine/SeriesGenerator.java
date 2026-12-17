package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Discipline;
import io.rollingstart.Pyramid;
import io.rollingstart.RaceLength;
import io.rollingstart.ScoringSystem;
import io.rollingstart.Series;
import io.rollingstart.TyreSupply;
import io.rollingstart.VoteRules;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// 2.0, Organization mode: now and then somebody starts a new series, with a generic name. It joins
// the bottom tier of a pyramid that has more than one, and runs like its neighbours there, or
// starts a pyramid of its own. It never adds a tier, which would change what every team above
// earns. Its first teams come with the offseason's other new teams.
public final class SeriesGenerator {
    private static final int FEWEST_TEAMS = 6, MOST_TEAMS = 10, TRACKS = 6;
    private static final double OWN_PYRAMID = 0.35, SPEC = 0.5, ELECTRIC = 0.2, PRESTIGE = 0.9;
    private static final List<String> FIRST = List.of("National", "Continental", "International", "Grand", "United", "Atlantic", "Pacific", "Northern", "Southern", "Classic", "Premium", "Open");
    private static final List<String> LAST = List.of("Series", "Championship", "Cup", "Trophy", "Challenge");

    private final DiceRoller dice;
    private final NameGenerator names;

    public SeriesGenerator(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    // Once each offseason, as the votes open
    Optional<Series> maybeStart(World world){
        VoteRules rules = world.getRules().votes();
        long started = world.votes().startedSeries().size(), before = world.allSeries().size() - started;
        if(before == 0 || started >= Math.max(1, Math.round(before * rules.mostNewSeries())) || !dice.chance(rules.newSeriesChance()))
            return Optional.empty();
        return start(world);
    }

    // Empty when there aren't enough tracks for one
    Optional<Series> start(World world){
        List<Series> bottoms = new ArrayList<>();   // one for each pyramid with more than one tier
        for(Pyramid p : world.pyramids())
            world.seriesIn(p.getID()).stream().filter(s -> !s.isClass()).max(Comparator.comparingInt(Series::getTier)).filter(s -> s.getTier() > 1).ifPresent(bottoms::add);
        bottoms.removeIf(s -> !enoughTracks(world, world.discipline(s.getId())));
        Series like = bottoms.isEmpty() || dice.chance(OWN_PYRAMID) ? null : bottoms.get(dice.draw(bottoms.size()));
        Discipline discipline = like != null ? world.discipline(like.getId()) : Discipline.CAR;
        if(!enoughTracks(world, discipline))
            return Optional.empty();
        String name = name(world, discipline);
        long points = like != null ? like.getScoringSystemId() : points(world);
        int cars = like != null ? like.getCarsPerTeam() : 1 + dice.roll(2);
        RaceLength length = like != null ? like.getRaceLength() : dice.chance(0.5) ? RaceLength.distanceKm(150 + 25 * dice.draw(7)) : RaceLength.minutes(45 + 15 * dice.draw(6));
        Double spec = (like != null ? like.isSpec() : dice.chance(SPEC)) ? (Double) 0.0 : null;
        int least = Math.max(world.getRules().universe().minTeamsFloor(), FEWEST_TEAMS);
        long pyramid = like != null ? like.getPyramidId()
            : world.addPyramid(name, Math.round(world.pyramids().stream().mapToDouble(Pyramid::getPrestige).min().orElse(1) * PRESTIGE * 100.0) / 100.0).getID();
        Series series = world.addSeries(name, pyramid, like != null ? like.getTier() : 1, cars, least, Math.max(least, MOST_TEAMS + 2 * dice.draw(2)), points, length,
            like != null ? like.getStages() : 1, null, spec, discipline);
        if(like != null && like.isSpecLocked())
            world.changeSpecLock(series.getId(), true);   // 2.1
        if(like != null)
            world.changeDriversPerCar(series.getId(), like.getDriversPerCar());
        if(spec == null && (like != null ? like.isElectric() : dice.chance(ELECTRIC)))
            world.changeElectric(series.getId(), true);
        if(like != null && like.isWomenOnly())
            world.changeWomenOnly(series.getId(), true);   // 2.1
        Optional<TyreSupply> tyres = like != null ? like.getTyres() : world.allSeries().stream().flatMap(s -> s.getTyres().stream()).findFirst();
        if(tyres.isPresent())   // pit stops, if the universe has them
            new TyreEngine(dice, names).supply(world, series.getId(), tyres.get().twoTypes());
        world.votes().seriesStarted(series.getId());
        return Optional.of(series);
    }

    private static boolean enoughTracks(World world, Discipline discipline){
        return world.tracks().stream().filter(t -> discipline.racesAt(t.getDiscipline())).count() >= TRACKS;
    }

    // Any points the universe has, as long as they need no stages
    private long points(World world){
        List<Long> used = world.allSeries().stream().map(Series::getScoringSystemId).distinct().toList();
        List<Long> plain = used.stream().filter(id -> world.scoringSystem(id).getStagePoints().isEmpty()).toList();
        List<Long> from = plain.isEmpty() ? used : plain;
        ScoringSystem picked = world.scoringSystem(from.get(dice.draw(from.size())));
        return picked.getId();
    }

    private String name(World world, Discipline discipline){
        List<String> kinds = switch(discipline){
            case CAR -> List.of("Touring Car", "Formula", "GT", "Sports Car", "Single-Seater", "Sprint");
            case KART -> List.of("Karting", "Kart");
            case MOTORBIKE -> List.of("Superbike", "Motorcycle", "Road Racing");
        };
        for(int n = 1; ; n++){
            String name = FIRST.get(dice.draw(FIRST.size())) + " " + kinds.get(dice.draw(kinds.size())) + " " + LAST.get(dice.draw(LAST.size())) + (n > 50 ? " " + n : "");
            if(world.allSeries().stream().noneMatch(s -> s.getName().equalsIgnoreCase(name)) && world.pyramids().stream().noneMatch(p -> p.getName().equalsIgnoreCase(name)))
                return name;
        }
    }
}
