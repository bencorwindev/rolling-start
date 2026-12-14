package io.rollingstart;

// 2.0, Organization mode: what an owner can decide themselves or leave to their staff, who
// follow the management style
public enum StaffArea {
    LINEUPS("Lineups"),
    CONTRACTS("Contracts"),
    ACADEMY("Academy"),
    DROPS("Mid-season drops"),
    ENGINEERS("Race engineers"),
    MARKET("Driver market"),
    SPENDING("Spending"),
    VOTES("Votes");   // the player's unless they hand it over

    private final String displayName;

    StaffArea(String displayName){
        this.displayName = displayName;
    }
    public String getDisplayName(){
        return displayName;
    }
}
