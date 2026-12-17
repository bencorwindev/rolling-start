package io.rollingstart.server;

import io.rollingstart.Driver;
import io.rollingstart.RaceConditions;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Stint;
import io.rollingstart.TyreSupply;
import io.rollingstart.World;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

// 2.0: the weather, safety cars and red flags of a race, for its page, the news and drivers' records
final class ConditionViews {
    private static final int GAMBLE_LAPS = 5;

    private ConditionViews(){}

    static Map<String, Object> view(World world, RaceResult result){
        RaceConditions c = result.getConditions();
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("weather", c.weather().stream().map(s -> Map.of("from", s.fromLap(), "sky", s.sky().name())).toList());
        view.put("rainDelayed", c.rainDelayed());
        view.put("cautions", c.cautions().stream().map(x -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("from", x.from());
            row.put("to", x.to());
            row.put("red", x.red());
            row.put("cause", x.causeDriverId() == null ? null : BrowseViews.driverLink(world, x.causeDriverId()));
            return row;
        }).toList());
        return view;
    }

    // Starts and wins in races with rain
    static Map<String, Object> wetRecord(World world, long driverId){
        int starts = 0, wins = 0;
        for(RaceResult r : world.raceResults())
            if(r.getConditions().isWet() && !r.isSprint()){
                Optional<RaceEntry> e = r.entryFor(driverId).filter(x -> x.gridPosition().isPresent());
                starts += e.isPresent() ? 1 : 0;
                wins += e.filter(x -> x.status().isClassified() && x.position().orElse(0) == 1).isPresent() ? 1 : 0;
            }
        return Map.of("starts", starts, "wins", wins);
    }

    // The one thing about a race's weather or safety cars worth a headline, if there is one
    static Optional<String> story(World world, RaceResult r, RaceEntry winner, String track, String series){
        RaceConditions c = r.getConditions();
        Driver d = world.driver(winner.driverId());
        if(slicksInTheRain(world, r, winner) >= GAMBLE_LAPS)
            return Optional.of(d.getName() + " gambles on slicks in the rain and wins at " + track + " (" + series + ")");
        Optional<RaceConditions.Caution> red = c.cautions().stream().filter(RaceConditions.Caution::red).findFirst();
        if(red.isPresent())
            return Optional.of("Red flag at " + track + (red.get().causeDriverId() != null ? " after " + world.driver(red.get().causeDriverId()).getName() + " stops on track"
                : c.skyOn(red.get().from()) == RaceConditions.Sky.WET ? " in heavy rain" : "") + "; " + d.getName() + " wins (" + series + ")");
        int total = r.getTotalLaps();
        if(c.restarts(total).stream().anyMatch(x -> (total - x.to()) * 10 <= total))
            return Optional.of("A late safety car sets up a sprint at " + track + ", and " + d.getName() + " wins it (" + series + ")");
        return c.isWet() ? Optional.of(d.getName() + " wins in the rain at " + track + " (" + series + ")") : Optional.empty();
    }

    private static int slicksInTheRain(World world, RaceResult r, RaceEntry entry){
        TyreSupply tyres = world.season(r.getSeason()).tyresFor(r.getSeriesId()).orElse(null);
        if(tyres == null || !r.getConditions().isWet() || tyres.types().stream().allMatch(t -> t.wetness() == 0))
            return 0;
        int laps = 0, lap = 0;
        for(Stint s : entry.stints())
            for(int i = 0; i < s.laps(); i++)
                if(r.getConditions().skyOn(++lap) != RaceConditions.Sky.DRY && tyres.types().get(s.tyre()).wetness() == 0)
                    laps++;
        return laps;
    }
}
