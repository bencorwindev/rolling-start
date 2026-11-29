package io.rollingstart;

// Rules for the shape of the universe. Each offseason, a series between its minimum and
// maximum rolls expansionChance for each open place (1.2), adding at most
// maxExpansionsPerSeries expansion teams.
public record UniverseRules(int minTeamsFloor, double expansionChance, int maxExpansionsPerSeries) {
    public UniverseRules {
        if(minTeamsFloor < 1)
            throw new IllegalArgumentException("Minimum teams floor must be at least 1");
        if(expansionChance < 0 || expansionChance > 1)
            throw new IllegalArgumentException("Expansion chance must be between 0 and 1");
        if(maxExpansionsPerSeries < 0)
            throw new IllegalArgumentException("Maximum expansions must not be negative");
    }

    // At least 3 teams per series; 10% per open place per offseason, at most two (1.2; was 20% per series, one)
    public static UniverseRules defaults(){
        return new UniverseRules(3, 0.10, 2);
    }
}
