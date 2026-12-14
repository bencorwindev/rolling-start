package io.rollingstart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

// 2.0: how a race unfolded: every car's position after every lap, worked out again from the
// stored result whenever it's asked for, so nothing is saved and it never changes.
//
// What the result fixes holds: the grid, tyres and stops, safety cars closing the field up, the
// order at the end of each stage, the lap each car retired on, and the finishing order and times.
// Between those a car runs at its pace (RaceRun), gives or takes a few seconds that come and go
// (seeded by the race and driver). Cars that retired have no full race to go by; theirs is an
// ordinary one up to their last lap.
public final class RaceStory {
    private static final double GRID_SECONDS = 0.7;    // between cars at the start
    private static final double SWING = 0.0012;        // of the race time
    private static final int WAVES = 3;

    // A car's effective rating, wet skill and tyre wear
    record Pace(double effective, double wetSkill, double tyreWear) {}

    // positions: on the grid, then after each lap the car ran
    public record Line(RaceEntry entry, List<Integer> positions) {
        public int at(int lap){
            return lap < positions.size() ? positions.get(lap) : 0;   // 0: out
        }
        public int laps(){
            return positions.size() - 1;
        }
    }

    private final int totalLaps;
    private final List<Line> lines = new ArrayList<>();

    RaceStory(Rules rules, RaceResult result, RaceStrategy strategy, Function<RaceEntry, Pace> paces){
        this.totalLaps = result.getTotalLaps();
        RaceConditions conditions = result.getConditions();
        List<RaceEntry> starters = result.carLeads().stream().filter(e -> e.gridPosition().isPresent() && e.status() != FinishStatus.DNS)
            .sorted(Comparator.comparingInt(e -> e.gridPosition().getAsInt())).toList();
        List<RaceEntry> cars = starters.stream().filter(e -> ranItAll(e) || e.lapsCompleted().getAsInt() > 0).toList();
        int n = cars.size();

        // The cars that ran the whole race as they were scored, then the others alongside them
        List<RaceRun.Car> all = new ArrayList<>(), ran = new ArrayList<>();
        Map<Integer, Integer> ranIndex = new HashMap<>();
        Random[] dice = new Random[n];
        for(int i = 0; i < n; i++){
            RaceEntry e = cars.get(i);
            dice[i] = new Random(31L * (31L * result.getSeason() + result.getRound()) + 1_000_003L * (e.driverId() + 1) + 7_919L * result.getSeriesId());
            RaceRun.Car car = car(e, paces.apply(e), rules.race(), conditions, strategy, dice[i]);
            all.add(car);
            if(ranItAll(e)){
                ranIndex.put(i, ran.size());
                ran.add(car);
            }
        }
        RaceRun.Trace whole = RaceRun.trace(rules, conditions, strategy, totalLaps, ran), everyone = RaceRun.trace(rules, conditions, strategy, totalLaps, all);

        RaceEntry winner = result.carLeads().stream().filter(e -> e.raceTimeMillis().isPresent()).findFirst().orElse(null);
        double raceSeconds = winner == null ? totalLaps * 90.0 : winner.raceTimeMillis().getAsLong() / 1000.0;
        double best = winner != null ? winner.raceScore().getAsDouble() : cars.stream().mapToDouble(e -> e.raceScore().getAsDouble()).max().orElse(1);
        double seconds = raceSeconds * rules.timing().gapFactor() / best;   // what a point of stored score is
        // The winner's score as worked out now: older races were scored by other rules
        double bestNow = winner != null ? whole.scores()[ranIndex.get(cars.indexOf(winner))] : java.util.Arrays.stream(everyone.scores()).max().orElse(1);
        double secondsNow = raceSeconds * rules.timing().gapFactor() / bestNow;

        boolean[] caution = new boolean[totalLaps + 1], closing = new boolean[totalLaps + 1];
        int greens = 0;
        for(int lap = 1; lap <= totalLaps; lap++)
            for(RaceConditions.Caution c : conditions.cautions())
                if(c.covers(lap)){
                    caution[lap] = true;
                    closing[lap] |= c.from() == lap;
                }
        for(int lap = 1; lap <= totalLaps; lap++)
            greens += caution[lap] ? 0 : 1;

        // Seconds lost each lap to the winner's average pace
        double[][] lost = new double[n][totalLaps + 1];
        int[][] lapsDown = new int[n][];
        for(int i = 0; i < n; i++){
            Integer k = ranIndex.get(i);
            RaceRun.Trace trace = k != null ? whole : everyone;
            int row = k != null ? k : i;
            lapsDown[i] = trace.lapsDown()[row];
            double[] wave = new double[WAVES];
            for(int w = 0; w < WAVES; w++)
                wave[w] = dice[i].nextGaussian() * SWING * raceSeconds / (w + 1);
            double before = 0;
            int green = 0;
            for(int lap = 1; lap <= totalLaps; lap++){
                lost[i][lap] = ((caution[lap] ? trace.reference() : bestNow) / totalLaps - trace.gains()[row][lap]) * secondsNow;
                if(caution[lap])
                    continue;
                double now = 0, done = (double) ++green / greens;
                for(int w = 0; w < WAVES; w++)
                    now += wave[w] * Math.sin((w + 1) * Math.PI * done);
                lost[i][lap] += now - before;
                before = now;
            }
        }

        // Stage by stage, with what's left over spread so that each ends in the order it did
        double[][] behind = new double[n][totalLaps + 1];
        for(int i = 0; i < n; i++)
            behind[i][0] = (cars.get(i).gridPosition().getAsInt() - 1) * GRID_SECONDS;
        List<Integer> ends = new ArrayList<>(result.getStageEndLaps());
        ends.add(totalLaps);
        int from = 0;
        for(int stage = 0; stage < ends.size(); stage++){
            int to = ends.get(stage);
            run(cars, behind, lost, lapsDown, closing, from, to, raceSeconds / totalLaps, rules.events().gapKept());
            Map<Integer, Double> due = stage < ends.size() - 1 ? stageOrder(cars, behind, stage, to) : finish(cars, winner, raceSeconds, best, seconds);
            int since = from + 1;
            for(int lap = from + 1; lap <= to; lap++)
                if(closing[lap])
                    since = lap;
            int laps = 0;
            for(int lap = since; lap <= to; lap++)
                laps += caution[lap] ? 0 : 1;
            boolean onlyGreen = laps > 0;
            laps = onlyGreen ? laps : to - since + 1;
            for(Map.Entry<Integer, Double> d : due.entrySet()){
                int i = d.getKey(), done = 0;
                double off = d.getValue() - behind[i][to];
                for(int lap = since; lap <= to; lap++){
                    if(!onlyGreen || !caution[lap])
                        done++;
                    behind[i][lap] += off * done / laps;
                }
            }
            from = to;
        }

        // Positions
        List<List<Integer>> positions = new ArrayList<>();
        for(int i = 0; i < n; i++)
            positions.add(new ArrayList<>(List.of(cars.get(i).gridPosition().getAsInt())));
        for(int lap = 1; lap <= totalLaps; lap++){
            int now = lap;
            List<Integer> order = new ArrayList<>();
            for(int i = 0; i < n; i++)
                if(running(cars.get(i), lap))
                    order.add(i);
            order.sort(Comparator.comparingDouble(i -> behind[i][now]));
            for(int p = 0; p < order.size(); p++)
                positions.get(order.get(p)).add(p + 1);
        }
        for(RaceEntry e : starters){
            int i = cars.indexOf(e);
            lines.add(new Line(e, i < 0 ? List.of(e.gridPosition().getAsInt()) : List.copyOf(positions.get(i))));
        }
    }

    // Every car that started, in grid order
    public List<Line> lines(){
        return List.copyOf(lines);
    }
    public int totalLaps(){
        return totalLaps;
    }

    // The car in front after a lap (0: on pole), if any is still running
    public Line leader(int lap){
        return lines.stream().filter(l -> l.at(lap) > 0).min(Comparator.comparingInt(l -> l.at(lap))).orElse(null);
    }

    private static boolean ranItAll(RaceEntry e){
        return e.status() == FinishStatus.FINISHED || e.status() == FinishStatus.DSQ;
    }
    private static boolean running(RaceEntry e, int lap){
        return ranItAll(e) || e.lapsCompleted().getAsInt() >= lap;
    }

    private RaceRun.Car car(RaceEntry e, Pace pace, RaceRules race, RaceConditions conditions, RaceStrategy strategy, Random dice){
        int roll = e.raceRoll().getAsInt();
        List<Stint> stints = e.stints();
        List<Integer> restarts = e.restartRolls();
        if(!ranItAll(e)){
            roll = dice.nextInt(race.dieSides()) + 1;
            restarts = new ArrayList<>();
            for(int i = 0; i < conditions.restarts(totalLaps).size(); i++)
                restarts.add(dice.nextInt(race.dieSides()) + 1);
            if(strategy != null){   // as if its last tyres had lasted to the flag
                stints = new ArrayList<>(stints);
                Stint last = stints.remove(stints.size() - 1);
                stints.add(new Stint(last.tyre(), last.laps() + totalLaps - e.lapsCompleted().getAsInt(), last.roll(), 0));
            }
        }
        return new RaceRun.Car(pace.effective(), pace.wetSkill(), e.gridBonusPercent().getAsDouble(), pace.tyreWear(), roll, stints, restarts);
    }

    private static void run(List<RaceEntry> cars, double[][] behind, double[][] lost, int[][] lapsDown, boolean[] closing, int from, int to, double lapSeconds, double gapKept){
        for(int lap = from + 1; lap <= to; lap++){
            double first = Double.POSITIVE_INFINITY;
            for(int i = 0; i < behind.length; i++)
                if(running(cars.get(i), lap))
                    first = Math.min(first, behind[i][lap - 1]);
            for(int i = 0; i < behind.length; i++){
                behind[i][lap] = behind[i][lap - 1];
                if(closing[lap] && running(cars.get(i), lap)){
                    double down = lapsDown[i][lap] * lapSeconds, rest = Math.max(0, behind[i][lap] - first - down);
                    behind[i][lap] = first + down + gapKept * rest;
                }
                behind[i][lap] += lost[i][lap];
            }
        }
    }

    // The gaps stay as they are, in the order the stage ended
    private static Map<Integer, Double> stageOrder(List<RaceEntry> cars, double[][] behind, int stage, int lap){
        List<Integer> order = new ArrayList<>();
        List<Double> gaps = new ArrayList<>();
        for(int i = 0; i < cars.size(); i++)
            if(cars.get(i).stagePositions().get(stage) > 0){
                order.add(i);
                gaps.add(behind[i][lap]);
            }
        order.sort(Comparator.comparingInt(i -> cars.get(i).stagePositions().get(stage)));
        gaps.sort(null);
        Map<Integer, Double> due = new HashMap<>();
        for(int p = 0; p < order.size(); p++)
            due.put(order.get(p), gaps.get(p) + p * 0.001);
        return due;
    }

    private Map<Integer, Double> finish(List<RaceEntry> cars, RaceEntry winner, double raceSeconds, double best, double seconds){
        Map<Integer, Double> due = new HashMap<>();
        for(int i = 0; i < cars.size(); i++){
            RaceEntry e = cars.get(i);
            if(winner != null && e.raceTimeMillis().isPresent())   // a lapped car's time, as if it had run on
                due.put(i, e.raceTimeMillis().getAsLong() / 1000.0 / e.lapsCompleted().getAsInt() * totalLaps - raceSeconds);
            else if(ranItAll(e))
                due.put(i, (best - e.raceScore().getAsDouble()) * seconds);
        }
        return due;
    }
}
