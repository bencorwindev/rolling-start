package io.rollingstart;

// Rules for the shape of the universe. Each offseason, a series between its minimum and
// maximum rolls expansionChance for each open place (1.2), adding at most
// maxExpansionsPerSeries expansion teams.
// 2.1: a new team the game names comes from an existing organization with existingOrganizationChance,
// if one can afford it (see TeamGenerator.newTeamDetails); otherwise a new organization founds it.
public record UniverseRules(int minTeamsFloor, double expansionChance, int maxExpansionsPerSeries, Double existingOrganizationChance) {
    private static final double EXISTING = 1.0 / 3;

    public UniverseRules(int minTeamsFloor, double expansionChance, int maxExpansionsPerSeries){
        this(minTeamsFloor, expansionChance, maxExpansionsPerSeries, EXISTING);
    }

    public UniverseRules {
        if(existingOrganizationChance == null)
            existingOrganizationChance = EXISTING;   // careers from before 2.1
        if(!(existingOrganizationChance >= 0 && existingOrganizationChance <= 1))
            throw new IllegalArgumentException("Existing organization chance must be between 0 and 1");
        if(minTeamsFloor < 1)
            throw new IllegalArgumentException("Minimum teams floor must be at least 1");
        if(expansionChance < 0 || expansionChance > 1)
            throw new IllegalArgumentException("Expansion chance must be between 0 and 1");
        if(maxExpansionsPerSeries < 0)
            throw new IllegalArgumentException("Maximum expansions must not be negative");
    }

    // At least 3 teams per series; 10% per open place per offseason, at most two (1.2; was 20% per series, one)
    public static UniverseRules defaults(){
        return new UniverseRules(3, 0.10, 2, EXISTING);
    }
}
