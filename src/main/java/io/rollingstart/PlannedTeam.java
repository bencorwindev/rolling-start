package io.rollingstart;

// A team the series must or may gain this offseason, rolled once in step 4 by
// World.planNewTeams. Each one is founded through addRequiredTeam or addExpansionTeam.
public record PlannedTeam(long seriesId, Kind kind) {
    public enum Kind { REQUIRED, EXPANSION }

    public PlannedTeam {
        if(kind == null)
            throw new IllegalArgumentException("Kind must not be null");
    }
}
