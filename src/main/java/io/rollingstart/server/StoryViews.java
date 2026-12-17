package io.rollingstart.server;

import io.rollingstart.FinishStatus;
import io.rollingstart.RaceConditions;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.RaceStory;
import io.rollingstart.Stint;
import io.rollingstart.Track;
import io.rollingstart.TyreSupply;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// 2.0: the race story page: every car's position lap by lap, who led, the stops and the key moments
final class StoryViews {
    private static final double LEAD_SHARE = 0.04;    // of the race: a shorter lead isn't a key moment
    private static final double LATE_SHARE = 0.1;     // the last part of the race
    private static final int FRONT = 5;               // retiring from here is a key moment
    private static final int IN_SIGHT = 10;           // and so is a slow stop from here
    private static final int SLOW_MILLIS = 5000;      // over the usual stop

    private StoryViews(){}

    // One driver in front, from the end of one lap to the end of another
    private record Lead(RaceStory.Line line, int from, int to) {
        int laps(){
            return to - from + 1;
        }
    }
    private record Moment(int lap, int order, String kind, List<Object> text) {}

    static Map<String, Object> race(World world, long resultId){
        RaceResult r = world.raceResults().stream().filter(x -> x.getId() == resultId).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("There is no such race"));
        int year = r.getSeason();
        Track track = world.track(r.getTrackId());
        TyreSupply tyres = world.season(year).tyresFor(r.getSeriesId()).orElse(null);
        RaceStory story = world.storyOf(r);
        Map<Long, RaceStory.Line> lineOf = new LinkedHashMap<>();
        for(RaceStory.Line l : story.lines())
            lineOf.put(l.entry().driverId(), l);
        List<Lead> leads = leads(story);

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", r.getId());
        view.put("year", year);
        view.put("week", world.season(year).weekOf(r.getRound()));
        view.put("seriesId", r.getSeriesId());
        view.put("series", world.series(r.getSeriesId()).getName(year));
        view.put("raceName", r.isSprint() ? world.raceTitle(r) : world.raceName(r.getSeriesId(), year, r.getRound()).orElse(null));
        view.put("track", track.getName(year));
        view.put("trackId", track.getId());
        view.put("trackType", track.getTrackType(year).name());
        view.put("country", track.getCountry(year).name());
        view.put("laps", r.getTotalLaps());
        view.put("tyreSupplier", tyres == null ? null : tyres.supplier());
        view.put("conditions", ConditionViews.view(world, r));
        view.put("stageEnds", r.getStageEndLaps());

        List<Map<String, Object>> cars = new ArrayList<>();
        for(RaceEntry e : r.carLeads()){
            RaceStory.Line line = lineOf.get(e.driverId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("position", e.position().isPresent() ? e.position().getAsInt() : null);
            row.put("driverId", e.driverId());
            row.put("name", world.driver(e.driverId()).getName());
            row.put("code", world.driver(e.driverId()).getCode());
            row.put("nationality", world.driver(e.driverId()).getNationality().name());
            List<RaceEntry> crew = r.crewOf(e);
            if(crew.size() > 1)
                row.put("crew", crew.stream().map(m -> BrowseViews.driverLink(world, m.driverId())).toList());
            row.put("teamId", e.teamId());
            row.put("team", world.team(e.teamId()).getName(year));
            row.put("grid", e.gridPosition().isPresent() ? e.gridPosition().getAsInt() : null);
            row.put("status", e.status().getDisplayName());
            row.put("laps", e.lapsCompleted().isPresent() ? e.lapsCompleted().getAsInt() : null);
            row.put("timeMillis", e.raceTimeMillis().isPresent() ? e.raceTimeMillis().getAsLong() : null);
            row.put("led", leads.stream().filter(l -> l.line() == line).mapToInt(Lead::laps).sum());
            row.put("positions", line == null ? List.of() : line.positions());
            row.put("stints", EngineerViews.stints(e, tyres));
            row.put("stops", tyres == null || line == null ? null : stops(e, line, tyres));
            row.put("pitMillis", tyres == null ? null : e.stints().stream().mapToInt(Stint::stopMillis).sum());
            cars.add(row);
        }
        view.put("cars", cars);
        view.put("leads", leads.stream().map(l -> Map.of("driver", BrowseViews.driverLink(world, l.line().entry().driverId()), "from", l.from(), "to", l.to())).toList());
        view.put("moments", moments(world, r, story, leads, tyres).stream().map(m -> Map.of("lap", m.lap(), "kind", m.kind(), "text", m.text())).toList());
        return view;
    }

    private static List<Lead> leads(RaceStory story){
        List<Lead> leads = new ArrayList<>();
        for(int lap = 1; lap <= story.totalLaps(); lap++){
            RaceStory.Line leader = story.leader(lap);
            if(leader == null)
                break;
            Lead last = leads.isEmpty() ? null : leads.get(leads.size() - 1);
            if(last != null && last.line() == leader)
                leads.set(leads.size() - 1, new Lead(leader, last.from(), lap));
            else
                leads.add(new Lead(leader, lap, lap));
        }
        return leads;
    }

    // Each stop: after which lap, onto what, how long, and the place before and after it
    private static List<Map<String, Object>> stops(RaceEntry e, RaceStory.Line line, TyreSupply tyres){
        List<Map<String, Object>> rows = new ArrayList<>();
        int lap = 0;
        for(int i = 0; i < e.stints().size() - 1; i++){
            Stint s = e.stints().get(i);
            lap += s.laps();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("lap", lap);
            row.put("tyre", tyres.types().get(e.stints().get(i + 1).tyre()).name());
            row.put("millis", s.stopMillis() == 0 ? null : s.stopMillis());
            row.put("before", line.at(lap - 1));
            row.put("after", line.at(lap));
            rows.add(row);
        }
        return rows;
    }

    private static boolean stoppedAfter(RaceEntry e, int lap){
        int end = 0;
        for(int i = 0; i < e.stints().size() - 1; i++){
            end += e.stints().get(i).laps();
            if(end == lap)
                return true;
        }
        return false;
    }

    private static List<Moment> moments(World world, RaceResult r, RaceStory story, List<Lead> leads, TyreSupply tyres){
        List<Moment> list = new ArrayList<>();
        int total = r.getTotalLaps();
        weather(world, r, tyres, list);
        if(!leads.isEmpty())
            leadMoments(world, r, story, leads, list);
        for(int k = 0; k < r.getStageEndLaps().size(); k++){
            int stage = k;
            r.carLeads().stream().filter(e -> !e.stagePositions().isEmpty() && e.stagePositions().get(stage) == 1).findFirst()
                .ifPresent(e -> list.add(new Moment(r.getStageEndLaps().get(stage), 3, "stage", List.of(driver(world, e), " wins stage " + (stage + 1)))));
        }
        for(RaceConditions.Caution c : r.getConditions().cautions()){
            List<Object> text = new ArrayList<>();
            text.add(c.red() ? "Red flag" : "Safety car");
            if(c.causeDriverId() != null){
                text.add(" after ");
                text.add(BrowseViews.driverLink(world, c.causeDriverId()));
                text.add(" stops on track");
            }
            else if(c.red() && r.getConditions().skyOn(c.from()) == RaceConditions.Sky.WET)
                text.add(" in heavy rain");
            long stops = r.carLeads().stream().filter(e -> java.util.stream.IntStream.rangeClosed(c.from(), c.to()).anyMatch(lap -> stoppedAfter(e, lap))).count();
            if(c.red() && tyres != null)
                text.add("; everyone gets a free tyre change");
            else if(stops > 0)
                text.add("; " + (stops == 1 ? "one car pits" : stops + " cars pit"));
            list.add(new Moment(c.from(), 1, c.red() ? "red" : "caution", text));
        }
        for(RaceStory.Line l : story.lines()){
            boolean retired = l.entry().status() == FinishStatus.DNF_CLASSIFIED || l.entry().status() == FinishStatus.DNF_NOT_CLASSIFIED;
            int place = l.at(l.laps());
            if(retired && place <= FRONT)
                list.add(new Moment(l.laps(), 4, "out", List.of(driver(world, l.entry()), l.laps() == 0 ? " starts " + NewsViews.ordinal(place) + " but is out on the first lap" : place == 1 ? " retires from the lead" : " retires from " + NewsViews.ordinal(place))));
        }
        if(tyres != null)
            slowStops(world, r, story, list);
        finish(world, r, story, list);
        list.removeIf(m -> m.lap() > total);
        list.sort(Comparator.comparingInt(Moment::lap).thenComparingInt(Moment::order));
        return list;
    }

    private static void leadMoments(World world, RaceResult r, RaceStory story, List<Lead> leads, List<Moment> list){
        int total = r.getTotalLaps(), shortest = Math.max(2, (int) Math.ceil(total * LEAD_SHARE));
        Lead first = leads.get(0);
        RaceStory.Line pole = story.lines().get(0);
        if(first.line().at(0) == 1)
            list.add(new Moment(1, 2, "lead", List.of(driver(world, first.line().entry()), " leads from pole")));
        else
            list.add(new Moment(1, 2, "lead", List.of(driver(world, first.line().entry()), " goes from " + NewsViews.ordinal(first.line().at(0)) + " to the lead on the first lap, ahead of ", driver(world, pole.entry()))));
        for(int i = 1; i < leads.size(); i++){
            Lead now = leads.get(i), before = leads.get(i - 1);
            boolean last = i == leads.size() - 1;
            if(now.laps() < shortest && !last)
                continue;
            RaceEntry ahead = before.line().entry();
            boolean led = leads.subList(0, i).stream().anyMatch(l -> l.line() == now.line());
            List<Object> text = new ArrayList<>(List.of(driver(world, now.line().entry())));
            if(before.line().at(now.from()) == 0)
                text.add(led ? " is back in front as " : " inherits the lead as ");
            else if(stoppedAfter(ahead, now.from()))
                text.add(led ? " is back in front as " : " takes the lead as ");
            else
                text.add(led ? " retakes the lead from " : " passes ");
            text.add(driver(world, ahead));
            if(before.line().at(now.from()) == 0)
                text.add(" retires");
            else if(stoppedAfter(ahead, now.from()))
                text.add(" pits");
            else if(!led)
                text.add(" for the lead");
            int left = total - now.from();
            if(last && left <= total * LATE_SHARE)
                text.add(left == 0 ? " on the last lap" : " with " + left + (left == 1 ? " lap" : " laps") + " to go");
            list.add(new Moment(now.from(), 2, "lead", text));
        }
    }

    private static void weather(World world, RaceResult r, TyreSupply tyres, List<Moment> list){
        List<RaceConditions.Spell> spells = r.getConditions().weather();
        if(r.getConditions().rainDelayed())
            list.add(new Moment(0, 0, "rain", List.of("Rain delays the start until the track is dry")));
        for(int i = 0; i < spells.size(); i++){
            RaceConditions.Spell s = spells.get(i);
            if(i == 0){
                if(s.sky() != RaceConditions.Sky.DRY)
                    list.add(new Moment(0, 0, "rain", List.of("The race starts on a " + s.sky().name().toLowerCase(java.util.Locale.ROOT) + " track")));
                continue;
            }
            boolean wetter = s.sky().ordinal() > spells.get(i - 1).sky().ordinal();
            List<Object> text = new ArrayList<>(List.of(s.sky() == RaceConditions.Sky.DRY ? "The track is dry" : !wetter ? "The track starts to dry" : s.sky() == RaceConditions.Sky.WET ? "Heavy rain arrives" : "Light rain arrives"));
            int until = i + 1 < spells.size() ? spells.get(i + 1).fromLap() : r.getTotalLaps() + 1;
            if(tyres != null)
                firstToChange(r, tyres, s, until).ifPresent(e -> {
                    text.add("; ");
                    text.add(driver(world, e));
                    text.add(" is the first to change tyres");
                });
            list.add(new Moment(s.fromLap(), 0, s.sky() == RaceConditions.Sky.DRY ? "dry" : "rain", text));
        }
    }

    // The car first onto the tyres this weather asks for, if one was alone in being first
    private static Optional<RaceEntry> firstToChange(RaceResult r, TyreSupply tyres, RaceConditions.Spell spell, int until){
        RaceEntry first = null;
        int firstLap = until;
        boolean alone = true;
        for(RaceEntry e : r.carLeads()){
            int lap = 0;
            for(int i = 1; i < e.stints().size(); i++){
                lap += e.stints().get(i - 1).laps();
                if(lap < spell.fromLap() || lap > firstLap || tyres.types().get(e.stints().get(i).tyre()).wetness() != spell.sky().ordinal())
                    continue;
                if(tyres.types().get(e.stints().get(i - 1).tyre()).wetness() == spell.sky().ordinal())
                    break;
                alone = first == null || lap < firstLap;
                first = e;
                firstLap = lap;
                break;
            }
        }
        return alone && firstLap < until ? Optional.ofNullable(first) : Optional.empty();
    }

    // Stops well over the usual for the race, from cars near the front, that cost places
    private static void slowStops(World world, RaceResult r, RaceStory story, List<Moment> list){
        List<Integer> times = story.lines().stream().flatMap(l -> l.entry().stints().stream()).map(Stint::stopMillis).filter(t -> t > 0).sorted().toList();
        if(times.isEmpty())
            return;
        int usual = times.get(times.size() / 2);
        for(RaceStory.Line l : story.lines()){
            int lap = 0;
            for(Stint s : l.entry().stints()){
                lap += s.laps();
                if(s.stopMillis() < usual + SLOW_MILLIS)
                    continue;
                int before = l.at(lap - 1), after = l.at(lap);
                if(before > 0 && before <= IN_SIGHT && after > before)
                    list.add(new Moment(lap, 5, "slow", List.of("A slow stop (" + String.format(java.util.Locale.ROOT, "%.1f", s.stopMillis() / 1000.0) + " s) drops ", driver(world, l.entry()), " from " + NewsViews.ordinal(before) + " to " + NewsViews.ordinal(after))));
            }
        }
    }

    private static void finish(World world, RaceResult r, RaceStory story, List<Moment> list){
        int total = r.getTotalLaps();
        RaceStory.Line front = story.leader(total);
        if(front != null && front.entry().status() == FinishStatus.DSQ)
            list.add(new Moment(total, 8, "out", List.of(driver(world, front.entry()), " crosses the line first but is disqualified")));
        List<RaceEntry> finishers = r.carLeads().stream().filter(e -> e.raceTimeMillis().isPresent()).toList();
        if(finishers.isEmpty())
            return;
        RaceEntry winner = finishers.get(0);
        List<Object> text = new ArrayList<>(List.of(driver(world, winner), " wins"));
        if(finishers.size() > 1){
            RaceEntry second = finishers.get(1);
            int laps = winner.lapsCompleted().getAsInt() - second.lapsCompleted().getAsInt();
            text.add(laps > 0 ? " by " + laps + (laps == 1 ? " lap" : " laps") + " from " : " by " + String.format(java.util.Locale.ROOT, "%.3f", (second.raceTimeMillis().getAsLong() - winner.raceTimeMillis().getAsLong()) / 1000.0) + " s from ");
            text.add(driver(world, second));
        }
        list.add(new Moment(total, 9, "flag", text));
    }

    private static Map<String, Object> driver(World world, RaceEntry e){
        return BrowseViews.driverLink(world, e.driverId());
    }
}
