package io.rollingstart;

// Rules for the shape of the universe.
public record UniverseRules(int minTeamsFloor, double expansionChance, int maxExpansionsPerSeries) {
    public UniverseRules {
        if(minTeamsFloor < 1)
            throw new IllegalArgumentException("Minimum teams floor must be at least 1");
        if(expansionChance < 0 || expansionChance > 1)
            throw new IllegalArgumentException("Expansion chance must be between 0 and 1");
        if(maxExpansionsPerSeries < 0)
            throw new IllegalArgumentException("Maximum expansions must not be negative");
    }

    // At least 3 teams per series; 20% expansion chance per series per offseason, at most one
    public static UniverseRules defaults(){
        return new UniverseRules(3, 0.20, 1);
    }
}
