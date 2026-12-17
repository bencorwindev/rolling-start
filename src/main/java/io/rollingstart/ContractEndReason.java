package io.rollingstart;

// Why a SeatContract ended before its end season. Natural expiry is not a
// reason: it follows from the end season and is never recorded.
public enum ContractEndReason {
    RELEASE_CLAUSE("Release clause"),
    BARRED_CHAMPION("Barred champion"),
    DROPPED("Dropped"),
    PROMOTED("Promoted"),
    RETIRED("Retired"),
    TEAM_FOLDED("Team folded"),
    WOMEN_ONLY("Series became women only"),   // 2.1
    EXTENDED("New contract"),      // 2.0: their organization signed them again before it ran out
    SEAT_REMOVED("Seat removed");   // the series cut its cars per team

    private final String displayName;

    ContractEndReason(String displayName){
        this.displayName = displayName;
    }

    public String getDisplayName(){
        return displayName;
    }
}
