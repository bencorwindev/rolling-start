package io.rollingstart;

import java.util.EnumSet;
import java.util.Set;

// How an organization spends. Ordered from the biggest spender to the smallest;
// generation and post-cut changes use the distance from NEUTRAL in this order.
// Change odds live in Rules and the management engine; this enum only defines
// what each style is and which changes are allowed.
public enum ManagementStyle {
    RECKLESS("Reckless", true),
    QUESTIONABLE("Questionable", true),
    STRATEGIC("Strategic", false),
    NEUTRAL("Neutral", false),
    CAUTIOUS("Cautious", false),
    PESSIMISTIC("Pessimistic", false),
    STINGY("Stingy", false),
    EXTRA_STINGY("Extra Stingy", false);

    private final String displayName;
    private final boolean canExceedForPriority;

    ManagementStyle(String displayName, boolean canExceedForPriority){
        this.displayName = displayName;
        this.canExceedForPriority = canExceedForPriority;
    }

    // Styles this one may change into during the offseason.
    // afterCut: the organization cut a team this offseason.
    // oneTeamLeft: that cut left the organization with a single team (only matters with afterCut).
    public Set<ManagementStyle> possibleChanges(boolean afterCut, boolean oneTeamLeft){
        boolean cutToOneTeam = afterCut && oneTeamLeft;
        return switch(this){
            case RECKLESS -> cutToOneTeam ? EnumSet.of(EXTRA_STINGY) : EnumSet.noneOf(ManagementStyle.class);
            case QUESTIONABLE -> afterCut ? EnumSet.of(RECKLESS, NEUTRAL, STRATEGIC) : EnumSet.of(RECKLESS, NEUTRAL);
            case STRATEGIC -> afterCut ? EnumSet.of(CAUTIOUS) : EnumSet.noneOf(ManagementStyle.class);
            case NEUTRAL -> EnumSet.of(QUESTIONABLE, CAUTIOUS);
            case CAUTIOUS -> EnumSet.of(NEUTRAL, PESSIMISTIC);
            case PESSIMISTIC -> EnumSet.of(CAUTIOUS, STINGY);
            case STINGY -> EnumSet.of(PESSIMISTIC, EXTRA_STINGY);
            case EXTRA_STINGY -> EnumSet.of(STINGY);
        };
    }

    public boolean canChangeTo(ManagementStyle newStyle, boolean afterCut, boolean oneTeamLeft){
        return possibleChanges(afterCut, oneTeamLeft).contains(newStyle);
    }

    public String getDisplayName(){
        return displayName;
    }
    // Pays its top target in full, whatever its limit (how much each style spends is in FinanceRules)
    public boolean canExceedForPriority(){
        return canExceedForPriority;
    }
}
