package io.rollingstart;

import java.util.Optional;

// A driver's outcome in one race. Declared in results-listing order, so the
// natural enum order (compareTo) sorts statuses the way results are listed:
// finishers, classified DNFs, unclassified DNFs, DNS, DNQ, DSQ.
// Which roll produces which status lives in Rules, not here.
// How results display each status:
//   FINISHED            position only (no code)
//   DNF_CLASSIFIED      position and "DNF"
//   DNF_NOT_CLASSIFIED  "DNF" only; position exists for ordering but is not shown
//   DNS                 "DNS" only; position exists for ordering but is not shown
//   DNQ, DSQ            code only; no position at all
// In short, results show a position exactly when the status is classified.
public enum FinishStatus {
    //                    code    display name             classified  racePosition  byScore
    FINISHED(            null,   "Finished",               true,       true,         true),
    DNF_CLASSIFIED(      "DNF",  "DNF (classified)",       true,       true,         true),
    DNF_NOT_CLASSIFIED(  "DNF",  "DNF (not classified)",   false,      true,         true),
    DNS(                 "DNS",  "Did not start",          false,      true,         false),
    DNQ(                 "DNQ",  "Did not qualify",        false,      false,        false),
    DSQ(                 "DSQ",  "Disqualified",           false,      false,        false);

    private final String code;
    private final String displayName;
    private final boolean classified;
    private final boolean hasRacePosition;
    private final boolean ordersByScore;

    FinishStatus(String code, String displayName, boolean classified, boolean hasRacePosition, boolean ordersByScore){
        this.code = code;
        this.displayName = displayName;
        this.classified = classified;
        this.hasRacePosition = hasRacePosition;
        this.ordersByScore = ordersByScore;
    }

    // Classified drivers score points by position
    public boolean isClassified(){
        return classified;
    }
    // Classified DNFs are eligible for fastest lap; unclassified ones are not
    public boolean isEligibleForFastestLap(){
        return classified;
    }
    // DNQ (never qualified) and DSQ (disqualified) are listed but get no race position
    public boolean hasRacePosition(){
        return hasRacePosition;
    }
    // Within this status, drivers are ordered by race score; otherwise ties use the random draw
    public boolean ordersByScore(){
        return ordersByScore;
    }
    // Short results label (DNF, DNS, ...); empty for FINISHED, which shows the position instead
    public Optional<String> getCode(){
        return Optional.ofNullable(code);
    }
    public String getDisplayName(){
        return displayName;
    }
}
