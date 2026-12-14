package io.rollingstart;

// 2.0, Organization mode: what an organization can spend on between seasons. Everything but the
// powertrain belongs to a team; a powertrain is the organization's, for one series.
public enum DevelopmentArea {
    AERODYNAMICS("Aerodynamics"),
    CHASSIS("Chassis"),
    RELIABILITY("Reliability"),
    PIT_CREW("Pit crew"),
    FACILITIES("Driver facilities"),
    POWERTRAIN("Powertrain");

    private final String displayName;

    DevelopmentArea(String displayName){
        this.displayName = displayName;
    }
    public String getDisplayName(){
        return displayName;
    }
}
