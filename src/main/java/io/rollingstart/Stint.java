package io.rollingstart;

// 2.0: one stint of a car's race: its tyre (an index into the season's TyreSupply types), the
// laps run on it, the stint's luck roll and how long the stop that ended it took, pit lane
// included (0 for the last stint). A finisher's stints cover the whole distance, even if it
// was lapped; a retired car's cover the laps it completed.
public record Stint(int tyre, int laps, int roll, int stopMillis) {
    public Stint {
        if(tyre < 0 || laps < 1 || roll < 1 || stopMillis < 0)
            throw new IllegalArgumentException("A stint needs a tyre, laps and a roll");
    }

    // The best roll among the stints, or this race roll without any
    public static int bestRoll(java.util.List<Stint> stints, int raceRoll){
        return stints.stream().mapToInt(Stint::roll).max().orElse(raceRoll);
    }
}
