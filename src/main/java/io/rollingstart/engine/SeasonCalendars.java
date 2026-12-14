package io.rollingstart.engine;

import io.rollingstart.Proposal;
import io.rollingstart.RaceLength;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

// 2.0, Organization mode: the coming season's calendars, last season's with the changes the teams
// voted for. Each race keeps its week, length, name and guests when others come and go.
// Classes race in their series' races, so they aren't listed.
public final class SeasonCalendars {
    // length null: the series' own; name null: the track's
    public record Race(long trackId, int week, RaceLength length, boolean guests, String name){
        // A race that stands out from the rest: computer owners leave it alone
        public boolean isSpecial(){
            return length != null || guests;
        }
    }

    private final Map<Long, List<Race>> races = new LinkedHashMap<>();

    private SeasonCalendars(){}

    public static SeasonCalendars of(World world){
        SeasonCalendars calendars = new SeasonCalendars();
        Map<Long, List<Long>> tracks = OffseasonRunner.suggestedCalendars(world);
        Map<Long, List<Integer>> weeks = new LinkedHashMap<>(OffseasonRunner.suggestedWeekends(world));
        tracks.forEach((id, list) -> weeks.computeIfAbsent(id, k -> java.util.stream.IntStream.rangeClosed(1, list.size()).boxed().toList()));
        Map<Long, List<Integer>> rounds = Season.roundsFor(weeks);
        Map<Long, Map<Integer, RaceLength>> lengths = OffseasonRunner.suggestedRaceLengths(world);
        Map<Long, Set<Integer>> guests = OffseasonRunner.suggestedGuestRaces(world);
        Map<Long, Map<Integer, String>> names = OffseasonRunner.suggestedRaceNames(world);
        tracks.forEach((id, list) -> {
            if(world.series(id).isClass())
                return;
            List<Race> own = new ArrayList<>();
            for(int i = 0; i < list.size(); i++){
                int round = rounds.get(id).get(i);
                own.add(new Race(list.get(i), weeks.get(id).get(i), lengths.getOrDefault(id, Map.of()).get(round),
                    guests.getOrDefault(id, Set.of()).contains(round), names.getOrDefault(id, Map.of()).get(round)));
            }
            calendars.races.put(id, own);
        });
        if(world.votes().isOpened())
            for(Proposal p : world.votes().of(world.upcomingYear()))
                if(p.passed() && p.idea().kind().isCalendar())
                    calendars.change(p.seriesId(), p.idea());
        return calendars;
    }

    public List<Race> races(long seriesId){
        return List.copyOf(races.getOrDefault(seriesId, List.of()));
    }
    public boolean has(long seriesId, long trackId){
        return races(seriesId).stream().anyMatch(r -> r.trackId() == trackId);
    }

    // A new calendar, one race a week from week 1
    void set(Series series, List<Long> tracks){
        List<Race> own = new ArrayList<>();
        for(long track : tracks)
            own.add(new Race(track, own.size() + 1, null, false, null));
        races.put(series.getId(), own);
    }

    private void change(long seriesId, Proposal.Idea idea){
        List<Race> own = races.get(seriesId);
        if(own == null)
            return;
        if(idea.kind() == Proposal.Kind.ADD_RACE){
            own.add(new Race(idea.trackId(), freeWeek(own), null, false, null));
            own.sort(Comparator.comparingInt(Race::week));
            return;
        }
        for(int i = 0; i < own.size(); i++)
            if(own.get(i).trackId() == idea.trackId()){
                Race race = own.remove(i);
                if(idea.kind() == Proposal.Kind.SWAP_RACE)
                    own.add(i, new Race(idea.otherId(), race.week(), null, false, null));
                return;
            }
    }

    // The middle of the longest break if it's longer than usual, else the week after the last race, else any free one
    private static int freeWeek(List<Race> own){
        List<Integer> gaps = new ArrayList<>();
        for(int i = 1; i < own.size(); i++)
            gaps.add(own.get(i).week() - own.get(i - 1).week());
        int longest = gaps.isEmpty() ? 1 : Math.max(1, gaps.stream().sorted().toList().get(gaps.size() / 2)), week = 0;
        for(int i = 0; i < gaps.size(); i++)
            if(gaps.get(i) > longest){
                longest = gaps.get(i);
                week = own.get(i).week() + gaps.get(i) / 2;
            }
        if(week > 0)
            return week;
        Set<Integer> used = new HashSet<>();
        own.forEach(r -> used.add(r.week()));
        int last = own.isEmpty() ? 0 : own.get(own.size() - 1).week();
        if(last < Season.MAX_WEEKENDS)
            return last + 1;
        for(int w = Season.MAX_WEEKENDS; w > 0; w--)
            if(!used.contains(w))
                return w;
        throw new IllegalStateException("The calendar is full");
    }

    OffseasonRunner.Pause confirm(World world, OffseasonRunner runner){
        Map<Long, List<Long>> tracks = new LinkedHashMap<>();
        Map<Long, List<Integer>> weeks = new LinkedHashMap<>();
        races.forEach((id, own) -> {
            tracks.put(id, own.stream().map(Race::trackId).toList());
            weeks.put(id, own.stream().map(Race::week).toList());
        });
        Map<Long, List<Integer>> rounds = Season.roundsFor(weeks);
        Map<Long, Map<Integer, RaceLength>> lengths = new LinkedHashMap<>();
        Map<Long, Set<Integer>> guests = new LinkedHashMap<>();
        Map<Long, Map<Integer, String>> names = new LinkedHashMap<>();
        races.forEach((id, own) -> {
            for(int i = 0; i < own.size(); i++){
                Race race = own.get(i);
                int round = rounds.get(id).get(i);
                if(race.length() != null)
                    lengths.computeIfAbsent(id, k -> new TreeMap<>()).put(round, race.length());
                if(race.guests())
                    guests.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(round);
                if(race.name() != null)
                    names.computeIfAbsent(id, k -> new TreeMap<>()).put(round, race.name());
            }
        });
        return runner.confirmCalendars(world, tracks, lengths, weeks, guests, names);
    }
}
