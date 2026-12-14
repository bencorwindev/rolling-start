package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Nationality;
import io.rollingstart.Track;
import io.rollingstart.TrackType;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// 2.0: made-up circuits, only when the user asks for them. Mostly road courses, with some
// street circuits and ovals, named after a family from their country.
public final class TrackGenerator {
    public static final int MOST = 20;
    private static final List<Integer> TYPES = List.of(6, 2, 2);   // road, street, oval

    private TrackGenerator(){}

    public static List<Track> add(World world, int count, DiceRoller dice, NameGenerator names){
        if(count < 1 || count > MOST)
            throw new IllegalArgumentException("Add 1 to " + MOST + " tracks at a time");
        Set<String> used = new HashSet<>();
        world.tracks().forEach(t -> used.add(t.getName().toLowerCase(Locale.ROOT)));
        List<Track> added = new ArrayList<>();
        Nationality[] all = Nationality.values();
        while(added.size() < count){
            Nationality country = all[dice.draw(all.length)];
            TrackType type = List.of(TrackType.ROAD, TrackType.STREET, TrackType.OVAL).get(Weighted.pick(dice, TYPES));
            String family = names.surnameOf(names.name(country, false, dice), country);
            String name = family + switch(type){
                case OVAL -> " Speedway";
                case STREET -> " Street Circuit";
                default -> " Park";
            };
            if(!used.add(name.toLowerCase(Locale.ROOT)))
                continue;
            int length = switch(type){
                case OVAL -> 800 + 100 * dice.draw(33);       // 0.8 to 4 km
                case STREET -> 2500 + 100 * dice.draw(36);    // 2.5 to 6 km
                default -> 3000 + 100 * dice.draw(36);        // 3 to 6.5 km
            };
            added.add(world.addTrack(name, country, type, length));
        }
        return List.copyOf(added);
    }
}
