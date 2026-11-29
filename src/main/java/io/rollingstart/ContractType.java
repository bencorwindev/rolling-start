package io.rollingstart;

// The kind of seat a SeatContract covers. Academy places are a separate class
// (AcademyContract), not a contract type. A driver may hold one of each type
// at once, plus one academy place. Limits (reserves per team, contract lengths)
// live in Rules.
//
// ENDURANCE (1.2): a driver racing in a series with one driver per car also joins a
// shared-car team as an extra driver in its first car, on weekends their main series
// doesn't race (the main seat always wins). One a season, at most one per team, on top
// of the team's seats; signed in the secondary market (offseason step 11).
public enum ContractType {
    RACE("Race"),
    RESERVE("Reserve"),
    ENDURANCE("Endurance seat");

    private final String displayName;

    ContractType(String displayName){
        this.displayName = displayName;
    }

    public String getDisplayName(){
        return displayName;
    }
}
