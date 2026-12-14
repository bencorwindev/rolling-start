package io.rollingstart;

import java.util.ArrayList;
import java.util.List;

// 2.0: what happened to everyone in a race: the weather, spell by spell, and the safety cars and
// red flags. No spells means it was dry throughout; rainDelayed is an oval race that waited for
// the track to dry.
public record RaceConditions(List<Spell> weather, boolean rainDelayed, List<Caution> cautions) {
    public enum Sky { DRY, DAMP, WET }

    // The weather from the start of a lap until the next spell
    public record Spell(int fromLap, Sky sky) {}

    // Laps from..to behind the safety car; a red flag takes a single lap, with the race stopped
    // after it. causeDriverId: whose car stopped on track, null for anything else.
    public record Caution(int from, int to, boolean red, Long causeDriverId) {
        public boolean covers(int lap){
            return from <= lap && lap <= to;
        }
    }

    public static final RaceConditions CLEAR = new RaceConditions(List.of(), false, List.of());

    public RaceConditions {
        weather = weather == null ? List.of() : List.copyOf(weather);
        cautions = cautions == null ? List.of() : List.copyOf(cautions);
        for(int i = 0; i < weather.size(); i++){
            Spell s = weather.get(i);
            if(s.sky() == null || (i == 0 ? s.fromLap() != 1 : s.fromLap() <= weather.get(i - 1).fromLap() || s.sky() == weather.get(i - 1).sky()))
                throw new IllegalArgumentException("Weather must start on lap 1 and change in order");
        }
        if(!weather.isEmpty() && (rainDelayed || weather.stream().allMatch(s -> s.sky() == Sky.DRY)))
            throw new IllegalArgumentException("A dry race has no weather to tell");
        for(int i = 0; i < cautions.size(); i++){
            Caution c = cautions.get(i);
            if(c.from() < 1 || c.to() < c.from() || (c.red() && c.to() != c.from()) || (i > 0 && c.from() <= cautions.get(i - 1).to()))
                throw new IllegalArgumentException("Safety cars must be in order and apart");
        }
    }

    // Nothing that changes how the race is run
    public boolean isPlain(){
        return weather.isEmpty() && cautions.isEmpty();
    }
    public boolean isWet(){
        return !weather.isEmpty();
    }

    public Sky skyOn(int lap){
        Sky sky = Sky.DRY;
        for(Spell s : weather)
            if(s.fromLap() <= lap)
                sky = s.sky();
        return sky;
    }

    // The share of the race run under a sky
    public double share(Sky sky, int totalLaps){
        int laps = 0;
        for(int lap = 1; lap <= totalLaps; lap++)
            if(skyOn(lap) == sky)
                laps++;
        return (double) laps / totalLaps;
    }

    // Safety cars and red flags the race went green again after
    public List<Caution> restarts(int totalLaps){
        return cautions.stream().filter(c -> c.to() < totalLaps).toList();
    }

    public boolean fits(int totalLaps){
        return weather.stream().allMatch(s -> s.fromLap() <= totalLaps) && cautions.stream().allMatch(c -> c.to() <= totalLaps);
    }

    // The same race as seen by another class in it, which covers fewer or more laps
    public RaceConditions scaled(int laps, int toLaps){
        if(laps == toLaps)
            return this;
        List<Spell> spells = new ArrayList<>();
        for(Spell s : weather){
            int from = s.fromLap() == 1 ? 1 : at(s.fromLap(), laps, toLaps);
            while(!spells.isEmpty() && spells.get(spells.size() - 1).fromLap() >= from)
                spells.remove(spells.size() - 1);
            if(spells.isEmpty() || spells.get(spells.size() - 1).sky() != s.sky())
                spells.add(new Spell(spells.isEmpty() ? 1 : from, s.sky()));
        }
        if(spells.stream().allMatch(s -> s.sky() == Sky.DRY))
            spells.clear();
        List<Caution> flags = new ArrayList<>();
        for(Caution c : cautions){
            int from = at(c.from(), laps, toLaps), to = c.red() ? from : Math.max(from, at(c.to(), laps, toLaps));
            if(flags.isEmpty() || flags.get(flags.size() - 1).to() < from)
                flags.add(new Caution(from, to, c.red(), c.causeDriverId()));
        }
        return new RaceConditions(spells, rainDelayed, flags);
    }

    private static int at(int lap, int laps, int toLaps){
        return Math.max(1, Math.min(toLaps, (int) Math.round((double) lap * toLaps / laps)));
    }
}
