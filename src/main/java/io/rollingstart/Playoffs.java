package io.rollingstart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// Works out a series' playoffs from its stored results (see PlayoffFormat). Nothing here
// is stored: the format is snapshotted on the Season, and everything else follows from
// the results, so a table can be rebuilt at any point of the season.
//
// The regular season is every race before the playoffs. Its order is points, then
// countback, then driver ID (for seeding, where a decision is needed the moment the
// regular season ends).
public final class Playoffs {
    public enum Status { IN, THROUGH, ELIMINATED, FINALIST, CHAMPION }

    // The playoffs as they stand
    public record State(
            boolean started,                     // the regular season is over
            List<Long> regularOrder,             // every driver in the regular season, best first
            Optional<Long> regularSeasonChampion,
            List<Long> qualifiers,               // in seed order
            List<Long> order,                    // playoff drivers, best first: the current round's field, then those eliminated (latest round first)
            Map<Long, Integer> playoffPoints,    // a playoff driver's points in the round they're in (or went out in)
            Map<Long, Status> status,
            Map<Long, Integer> eliminatedInRound,   // 1-based round
            int currentRound,                    // 1-based; rounds + 1 is the final; 0 before the playoffs
            int advancing,                       // drivers going through the current round (0 in the final)
            boolean complete,
            Optional<Long> champion) {}

    private Playoffs(){}

    public static State compute(PlayoffFormat format, List<RaceResult> resultsInRoundOrder, int seasonRaces){
        int regularRaces = seasonRaces - format.totalRaces();
        if(regularRaces < 1)
            throw new IllegalArgumentException("A series with playoffs needs at least one regular-season race");
        List<RaceResult> results = List.copyOf(resultsInRoundOrder);
        List<RaceResult> regular = results.subList(0, Math.min(regularRaces, results.size()));

        Standings.Tally tally = new Standings.Tally();
        Map<Long, Integer> wins = new HashMap<>();
        Map<Long, Integer> stageWins = new HashMap<>();
        for(RaceResult result : regular)
            for(RaceEntry e : result.getEntries()){
                tally.add(e.driverId(), e);
                if(!result.isSprint() && e.status().isClassified() && e.position().orElse(0) == 1)   // 2.1: sprint points count, not their wins
                    wins.merge(e.driverId(), 1, Integer::sum);
                stageWins.merge(e.driverId(), e.stageWins(), Integer::sum);
            }
        List<Long> regularOrder = new ArrayList<>();
        for(List<Standing> group : tally.groups())
            group.forEach(s -> regularOrder.add(s.id()));
        Map<Long, Integer> regularIndex = new HashMap<>();
        for(int i = 0; i < regularOrder.size(); i++)
            regularIndex.put(regularOrder.get(i), i);

        boolean started = results.size() >= regularRaces;
        if(!started)
            return new State(false, regularOrder, Optional.empty(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), 0, 0, false, Optional.empty());

        // Qualifiers: winners first (wins, then regular position), then by regular position
        List<Long> winners = new ArrayList<>(wins.keySet());
        winners.sort(Comparator.comparingInt((Long d) -> -wins.get(d)).thenComparingInt(regularIndex::get));
        List<Long> qualifiers = new ArrayList<>(winners.subList(0, Math.min(format.qualifiers(), winners.size())));
        for(long d : regularOrder)
            if(qualifiers.size() < format.qualifiers() && !qualifiers.contains(d))
                qualifiers.add(d);
        Map<Long, Integer> bank = new HashMap<>();
        for(long d : qualifiers)
            bank.put(d, format.winPoints() * wins.getOrDefault(d, 0) + format.stageWinPoints() * stageWins.getOrDefault(d, 0)
                + format.seedBonusFor(regularIndex.get(d) + 1));

        Map<Long, Integer> points = new LinkedHashMap<>();
        Map<Long, Status> status = new LinkedHashMap<>();
        Map<Long, Integer> eliminatedIn = new LinkedHashMap<>();
        List<List<Long>> eliminated = new ArrayList<>();   // per round, in order
        List<Long> field = List.copyOf(qualifiers);
        int next = regularRaces;
        int roundCount = format.rounds().size() + 1;
        for(int i = 0; i < roundCount; i++){
            boolean isFinal = i == roundCount - 1;
            int races = isFinal ? format.finalRaces() : format.rounds().get(i).races();
            List<RaceResult> round = results.subList(Math.min(next, results.size()), Math.min(next + races, results.size()));
            boolean complete = round.size() == races;
            Map<Long, Integer> roundPoints = new HashMap<>();
            Map<Long, Integer> best = new HashMap<>();
            Map<Long, Integer> roundWins = new HashMap<>();
            Map<Long, Integer> roundStageWins = new HashMap<>();
            Set<Long> inField = new HashSet<>(field);
            for(RaceResult result : round)
                for(RaceEntry e : result.getEntries()){
                    if(!inField.contains(e.driverId()))
                        continue;
                    roundPoints.merge(e.driverId(), e.points(), Integer::sum);
                    if(e.status().isClassified()){
                        best.merge(e.driverId(), e.position().getAsInt(), Math::min);
                        if(e.position().getAsInt() == 1)
                            roundWins.merge(e.driverId(), 1, Integer::sum);
                    }
                    roundStageWins.merge(e.driverId(), e.stageWins(), Integer::sum);
                }
            Map<Long, Integer> score = new HashMap<>();
            for(long d : field)
                score.put(d, (isFinal ? 0 : bank.get(d)) + roundPoints.getOrDefault(d, 0));   // the final starts everyone level
            Comparator<Long> byScore = Comparator.comparingInt((Long d) -> -score.get(d))
                .thenComparingInt(d -> best.getOrDefault(d, Integer.MAX_VALUE)).thenComparingInt(regularIndex::get);

            if(isFinal){
                List<Long> ranked = new ArrayList<>(field);
                if(format.finalRule() == PlayoffFormat.FinalRule.BEST_FINISHER && complete){
                    List<Long> listing = round.get(round.size() - 1).getEntries().stream().map(RaceEntry::driverId).toList();
                    ranked.sort(Comparator.comparingInt((Long d) -> listing.indexOf(d) < 0 ? Integer.MAX_VALUE : listing.indexOf(d)).thenComparing(byScore));
                }
                else
                    ranked.sort(byScore);
                for(long d : ranked){
                    points.put(d, score.get(d));
                    status.put(d, complete && d == ranked.get(0) ? Status.CHAMPION : Status.FINALIST);
                }
                return state(regularOrder, qualifiers, ranked, eliminated, points, status, eliminatedIn, i + 1, 0, complete,
                    complete ? Optional.of(ranked.get(0)) : Optional.empty());
            }

            int advancing = Math.min(format.rounds().get(i).advancing(), field.size());
            List<Long> through = new ArrayList<>(field.stream().filter(roundWins::containsKey).sorted(byScore).toList());
            if(through.size() > advancing)
                through = new ArrayList<>(through.subList(0, advancing));
            Set<Long> locked = new HashSet<>(through);
            List<Long> rest = new ArrayList<>(field.stream().filter(d -> !locked.contains(d)).sorted(byScore).toList());
            List<Long> ranked = new ArrayList<>(through);
            ranked.addAll(rest);
            if(!complete){
                for(long d : ranked){
                    points.put(d, score.get(d));
                    status.put(d, locked.contains(d) ? Status.THROUGH : Status.IN);
                }
                return state(regularOrder, qualifiers, ranked, eliminated, points, status, eliminatedIn, i + 1, advancing, false, Optional.empty());
            }
            List<Long> out = ranked.subList(advancing, ranked.size());
            for(long d : out){
                points.put(d, score.get(d));
                status.put(d, Status.ELIMINATED);
                eliminatedIn.put(d, i + 1);
            }
            eliminated.add(List.copyOf(out));
            for(long d : field)
                bank.merge(d, format.winPoints() * roundWins.getOrDefault(d, 0) + format.stageWinPoints() * roundStageWins.getOrDefault(d, 0), Integer::sum);
            field = List.copyOf(ranked.subList(0, advancing));
            next += races;
        }
        throw new IllegalStateException("unreachable");
    }

    private static State state(List<Long> regularOrder, List<Long> qualifiers, List<Long> current, List<List<Long>> eliminated,
                               Map<Long, Integer> points, Map<Long, Status> status, Map<Long, Integer> eliminatedIn,
                               int round, int advancing, boolean complete, Optional<Long> champion){
        List<Long> order = new ArrayList<>(current);
        for(int r = eliminated.size() - 1; r >= 0; r--)
            order.addAll(eliminated.get(r));
        return new State(true, List.copyOf(regularOrder), regularOrder.isEmpty() ? Optional.empty() : Optional.of(regularOrder.get(0)),
            List.copyOf(qualifiers), List.copyOf(order), Map.copyOf(points), Map.copyOf(status), Map.copyOf(eliminatedIn), round, advancing, complete, champion);
    }
}
