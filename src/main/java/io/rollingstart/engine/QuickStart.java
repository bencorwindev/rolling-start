package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.Pyramid;
import io.rollingstart.RaceLength;
import io.rollingstart.Rules;
import io.rollingstart.ScoringSystem;
import io.rollingstart.Series;
import io.rollingstart.Track;
import io.rollingstart.TrackType;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// A ready-made sample universe with generated names (nothing real ships): one
// pyramid of three series, ten teams each, a mixed set of tracks, generated
// organizations (the ten top-tier organizations also run a team below), the
// starting field, car numbers and the first season under way.
public final class QuickStart {
    private QuickStart(){}

    private static final int TEAMS_PER_SERIES = 10;

    public static World create(Rules rules, int firstYear, DiceRoller dice, NameGenerator names){
        World world = universe(rules, firstYear, dice, names);
        begin(world, dice, names);
        return world;
    }

    // Everything but the drivers, so the player can found their organization first (2.0)
    public static World universe(Rules rules, int firstYear, DiceRoller dice, NameGenerator names){
        World world = new World(rules, firstYear);
        Pyramid pyramid = world.addPyramid("Open Wheel", 1.0);
        ScoringSystem points = world.addScoringSystem("Standard", List.of(20, 15, 12, 10, 8, 6, 4, 3, 2, 1), 1, 1, 10);
        Series premier = world.addSeries("Premier Series", pyramid.getID(), 1, 2, 8, 12, points.getId(), RaceLength.distanceKm(250));
        Series second = world.addSeries("Challenger Series", pyramid.getID(), 2, 2, 8, 12, points.getId(), RaceLength.distanceKm(250));
        Series third = world.addSeries("Academy Series", pyramid.getID(), 3, 2, 8, 12, points.getId(), RaceLength.distanceKm(250));
        world.changeSeriesAbbreviation(premier.getId(), "PS");
        world.changeSeriesAbbreviation(second.getId(), "CS");
        world.changeSeriesAbbreviation(third.getId(), "AS");

        Set<String> used = new HashSet<>();
        List<Track> tracks = new ArrayList<>();
        Object[][] layouts = {
            {TrackType.ROAD, 5400}, {TrackType.ROAD, 4700}, {TrackType.STREET, 3300}, {TrackType.ROAD, 5900}, {TrackType.OVAL, 2400},
            {TrackType.ROAD, 4300}, {TrackType.STREET, 5100}, {TrackType.ROAD, 3900}, {TrackType.OVAL, 4000}, {TrackType.ROAD, 5200},
            {TrackType.STREET, 2800}, {TrackType.ROAD, 4600}, {TrackType.OVAL, 1600}, {TrackType.ROAD, 6100}};
        for(Object[] layout : layouts){
            Nationality country = randomCountry(dice);
            TrackType type = (TrackType) layout[0];
            String suffix = type == TrackType.OVAL ? " Speedway" : type == TrackType.STREET ? " Street Circuit" : " Park";
            tracks.add(world.addTrack(unique(surname(names, country, dice) + suffix, used), country, type, (int) layout[1]));
        }

        TeamGenerator teams = new TeamGenerator(dice);
        List<Organization> topOrganizations = new ArrayList<>();
        for(Series series : List.of(premier, second, third))
            for(int i = 0; i < TEAMS_PER_SERIES; i++){
                Nationality country = randomCountry(dice);
                String family = surname(names, country, dice);
                Organization owner;
                if(series == second && i < topOrganizations.size() / 2)
                    owner = topOrganizations.get(i);   // half the top organizations also run a second-tier team
                else if(series == third && i < topOrganizations.size() / 2)
                    owner = topOrganizations.get(topOrganizations.size() / 2 + i);   // the other half run a third-tier team
                else{
                    owner = world.addOrganization(unique(family + " Motorsport", used), teams.managementStyle(rules.generation()), TeamGenerator.startingBalance(world, series.getId()));
                    if(series == premier)
                        topOrganizations.add(owner);
                }
                double rating = Math.max(0.5, Math.min(2.5, Math.round(Weighted.clustered(dice, rules.generation().teamRatingCenter(), rules.generation().teamRatingSpread()) * 100.0) / 100.0));
                world.addStartingTeam(unique(family + " Racing", used), series.getId(), owner.getId(), country, rating, Specialties.roll(dice, rules.progression()));
            }

        return world;
    }

    // The starting field, the calendars and the first season, for a universe made above
    public static void begin(World world, DiceRoller dice, NameGenerator names){
        new StartingField(dice, names).generateAndSign(world);
        List<Track> tracks = List.copyOf(world.tracks());
        List<Series> series = List.copyOf(world.allSeries());
        Series premier = series.get(0), second = series.get(1), third = series.get(2);
        Map<Long, List<Long>> calendars = new LinkedHashMap<>();
        calendars.put(premier.getId(), tracks.stream().map(Track::getId).toList());
        calendars.put(second.getId(), tracks.subList(0, 10).stream().map(Track::getId).toList());
        calendars.put(third.getId(), tracks.subList(0, 8).stream().map(Track::getId).toList());
        world.setCalendars(calendars);
        new CarNumberEngine(dice).assign(world);
        world.startSeason();
    }

    private static Nationality randomCountry(DiceRoller dice){
        Nationality[] all = Nationality.values();
        return all[dice.roll(all.length) - 1];
    }

    private static String surname(NameGenerator names, Nationality country, DiceRoller dice){
        String[] parts = names.name(country, false, dice).split(" ");
        return parts[parts.length - 1];
    }

    private static String unique(String name, Set<String> used){
        String candidate = name;
        for(int n = 2; !used.add(candidate); n++)
            candidate = name + " " + n;
        return candidate;
    }
}
