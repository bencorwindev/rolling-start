package io.rollingstart;

// The kind of seat a SeatContract covers. Academy places are a separate class
// (AcademyContract), not a contract type. A driver may hold one of each type
// at once, plus one academy place. Limits (reserves per team, contract lengths)
// live in Rules.
public enum ContractType {
    RACE("Race"),
    RESERVE("Reserve");

    private final String displayName;

    ContractType(String displayName){
        this.displayName = displayName;
    }

    public String getDisplayName(){
        return displayName;
    }
}
