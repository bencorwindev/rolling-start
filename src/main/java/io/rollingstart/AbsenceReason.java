package io.rollingstart;

// Why a contracted driver misses races and later returns. Mid-season drops and
// promotions are permanent replacements, not absences.
public enum AbsenceReason {
    INJURY("Injury", true),
    ILLNESS("Illness", true),
    CALL_UP("Call-up", false),
    RESTED("Rested", false);   // 2.0: an owner left them out of a race

    private final String displayName;
    private final boolean medical;

    AbsenceReason(String displayName, boolean medical){
        this.displayName = displayName;
        this.medical = medical;
    }

    // Injury and illness count the same for free-agent signing eligibility
    public boolean isMedical(){
        return medical;
    }
    public String getDisplayName(){
        return displayName;
    }
}
