package io.rollingstart;

import java.util.List;

// 2.0: a race with rain, safety cars or red flags, lap by lap. The simulator and World's check of
// its result both use this, so it draws no dice. Without any of those it gives the same scores as
// RaceStrategy.raceScore.
//
// Each green lap a car gains its share of score at its pace: its rating (with the driver's wet
// skill in the rain), its bonus and the roll it's running on, which is new after every stop and
// every restart. Tyres and stops take some off. Behind the safety car nobody gains, and the
// field closes up as it comes out.
public final class RaceRun {
    private RaceRun(){}

    // A car that ran the whole race; restartRolls has one for every restart
    public record Car(double effective, double wetSkill, double bonusPercent, double tyreWear, int raceRoll, List<Stint> stints, List<Integer> restartRolls) {}

    // Lap by lap (from 1): what each car gained, the laps it was down as a safety car came out, and
    // its score after the last lap. reference: the score the gains behind a safety car are part of.
    record Trace(double[][] gains, int[][] lapsDown, double[] scores, double reference) {}

    // Each car's race score, in order. strategy: null without pit stops.
    public static double[] scores(Rules rules, RaceConditions conditions, RaceStrategy strategy, int totalLaps, List<Car> cars){
        double[] scores = trace(rules, conditions, strategy, totalLaps, cars).scores();
        for(int i = 0; i < scores.length; i++)
            scores[i] = Math.round(Math.max(1, scores[i]) * 100.0) / 100.0;
        return scores;
    }

    static Trace trace(Rules rules, RaceConditions conditions, RaceStrategy strategy, int totalLaps, List<Car> cars){
        RaceRules race = rules.race();
        EventRules events = rules.events();
        double gapFactor = Math.max(0.01, rules.timing().gapFactor()), middle = (race.dieSides() + 1) / 2.0;
        double reference = cars.stream().mapToDouble(c -> c.effective() * (1 + c.bonusPercent() / 100.0) * (race.rollBase() + middle)).max().orElse(1);
        RaceConditions.Sky[] sky = new RaceConditions.Sky[totalLaps + 1];
        RaceConditions.Caution[] caution = new RaceConditions.Caution[totalLaps + 1];
        for(int lap = 1; lap <= totalLaps; lap++){
            sky[lap] = conditions.skyOn(lap);
            for(RaceConditions.Caution c : conditions.cautions())
                if(c.covers(lap))
                    caution[lap] = c;
        }
        double[][] gains = new double[cars.size()][];
        for(int i = 0; i < gains.length; i++)
            gains[i] = gains(cars.get(i), race, events, strategy, totalLaps, gapFactor, middle, reference, sky, caution);
        double[] scores = new double[cars.size()];
        int[][] lapsDown = new int[cars.size()][totalLaps + 1];
        double lapUnit = reference / (totalLaps * gapFactor);   // what a lap's lead is in score
        for(int lap = 1; lap <= totalLaps; lap++){
            if(caution[lap] != null && caution[lap].from() == lap){
                double most = Double.NEGATIVE_INFINITY;
                for(double score : scores)
                    most = Math.max(most, score);
                for(int i = 0; i < scores.length; i++){
                    double behind = most - scores[i], laps = Math.floor(behind / lapUnit) * lapUnit;
                    lapsDown[i][lap] = (int) Math.floor(behind / lapUnit);
                    scores[i] = most - laps - events.gapKept() * (behind - laps);
                }
            }
            for(int i = 0; i < scores.length; i++)
                scores[i] += gains[i][lap];
        }
        return new Trace(gains, lapsDown, scores, reference);
    }

    private static double[] gains(Car car, RaceRules race, EventRules events, RaceStrategy strategy, int totalLaps, double gapFactor, double middle, double reference,
                                  RaceConditions.Sky[] sky, RaceConditions.Caution[] caution){
        // The roll each lap runs on, and how evenly the green laps are split between them
        int[] run = new int[totalLaps + 1], rolls = new int[car.stints().size() + car.restartRolls().size() + 1], green = new int[rolls.length];
        int runs = 0, stint = 0, stintEnd = strategy == null ? totalLaps : car.stints().get(0).laps(), restart = 0, greens = 0;
        rolls[0] = strategy == null ? car.raceRoll() : car.stints().get(0).roll();
        for(int lap = 1; lap <= totalLaps; lap++){
            if(lap > stintEnd){
                stint++;
                stintEnd += car.stints().get(stint).laps();
                rolls[++runs] = car.stints().get(stint).roll();
            }
            if(caution[lap] == null && lap > 1 && caution[lap - 1] != null)
                rolls[++runs] = car.restartRolls().get(restart++);
            else if(caution[lap] != null && lap > 1 && caution[lap - 1] != null && caution[lap - 1] != caution[lap])
                restart++;   // one safety car straight after another: that restart never ran
            run[lap] = runs;
            if(caution[lap] == null){
                green[runs]++;
                greens++;
            }
        }
        double squares = 0;
        for(int laps : green)
            squares += (double) laps * laps / Math.max(1, greens) / Math.max(1, greens);
        double spread = squares > 0 ? 1 / Math.sqrt(squares) : 1;

        double[] gains = new double[totalLaps + 1];
        double pace = 0;
        for(int lap = 1; lap <= totalLaps; lap++){
            double rating = (car.effective() + car.wetSkill() * events.skillShare(sky[lap])) * (1 + car.bonusPercent() / 100.0);
            gains[lap] = caution[lap] != null ? reference / totalLaps : rating * (race.rollBase() + middle + (rolls[run[lap]] - middle) * spread) / totalLaps;
            pace += gains[lap];
        }
        if(strategy == null)
            return gains;
        stint = 0;
        stintEnd = car.stints().get(0).laps();
        int age = 0;
        for(int lap = 1; lap <= totalLaps; lap++){
            if(lap > stintEnd){
                stint++;
                stintEnd += car.stints().get(stint).laps();
                age = 0;
            }
            Stint now = car.stints().get(stint);
            double lost = -strategy.plans().get(0).loss() / totalLaps;
            if(caution[lap] == null)
                lost += strategy.lapLoss(now.tyre(), age++, car.tyreWear()) + events.wrongTyre(strategy.wetness(now.tyre()), sky[lap]) / totalLaps;
            if(lap == stintEnd)
                lost += strategy.stopLoss(now.stopMillis());
            gains[lap] -= pace * lost / gapFactor;
        }
        return gains;
    }
}
