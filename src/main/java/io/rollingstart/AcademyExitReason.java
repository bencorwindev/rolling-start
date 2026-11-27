package io.rollingstart;

// Why a driver left an academy.
public enum AcademyExitReason {
    GRADUATED("Graduated"),                          // tier-1 seat with the organization's own team
    AGE_LIMIT("Age limit"),                          // reached 26
    DROPPED("Dropped"),                              // consecutive underperformance
    NO_SEAT("No seat"),                              // 2 consecutive seasons without a seat
    ORGANIZATION_INACTIVE("Organization inactive"),
    RETIRED("Retired");

    private final String displayName;

    AcademyExitReason(String displayName){
        this.displayName = displayName;
    }

    public String getDisplayName(){
        return displayName;
    }
}
