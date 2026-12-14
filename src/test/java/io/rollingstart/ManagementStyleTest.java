package io.rollingstart;

import static io.rollingstart.ManagementStyle.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class ManagementStyleTest {
    private static Set<ManagementStyle> none(){
        return EnumSet.noneOf(ManagementStyle.class);
    }

    @Nested
    class Definitions{
        @Test void orderFromBiggestToSmallestSpender(){
            assertEquals(java.util.List.of(RECKLESS, QUESTIONABLE, STRATEGIC, NEUTRAL, CAUTIOUS, PESSIMISTIC, STINGY, EXTRA_STINGY),
                java.util.List.of(ManagementStyle.values()));
        }
        // 2.0: the big spenders are more extreme than the savers (Ben)
        @Test void spendingByStyle(){
            FinanceRules rules = FinanceRules.defaults();
            for(int i = 1; i < values().length; i++){
                assertTrue(rules.payShare(values()[i]) < rules.payShare(values()[i - 1]));
                assertTrue(rules.bid(values()[i]) <= rules.bid(values()[i - 1]));
                assertTrue(rules.savingsShare(values()[i]) < rules.savingsShare(values()[i - 1]));
                assertTrue(rules.debtAllowed(values()[i]) <= rules.debtAllowed(values()[i - 1]));
            }
            assertTrue(rules.payShare(RECKLESS) - 1 > 2 * (1 - rules.payShare(EXTRA_STINGY)));
        }
        @Test void canExceedForPriority(){
            assertEquals(EnumSet.of(RECKLESS, QUESTIONABLE),
                EnumSet.copyOf(java.util.Arrays.stream(values()).filter(ManagementStyle::canExceedForPriority).toList()));
        }
        @Test void displayNames(){
            assertEquals("Extra Stingy", EXTRA_STINGY.getDisplayName());
            assertEquals("Neutral", NEUTRAL.getDisplayName());
        }
    }

    @Nested
    class NormalChanges{
        @Test void reckless(){ assertEquals(none(), RECKLESS.possibleChanges(false, false)); }
        @Test void questionable(){ assertEquals(EnumSet.of(RECKLESS, NEUTRAL), QUESTIONABLE.possibleChanges(false, false)); }
        @Test void strategic(){ assertEquals(none(), STRATEGIC.possibleChanges(false, false)); }
        @Test void neutral(){ assertEquals(EnumSet.of(QUESTIONABLE, CAUTIOUS), NEUTRAL.possibleChanges(false, false)); }
        @Test void cautious(){ assertEquals(EnumSet.of(NEUTRAL, PESSIMISTIC), CAUTIOUS.possibleChanges(false, false)); }
        @Test void pessimistic(){ assertEquals(EnumSet.of(CAUTIOUS, STINGY), PESSIMISTIC.possibleChanges(false, false)); }
        @Test void stingy(){ assertEquals(EnumSet.of(PESSIMISTIC, EXTRA_STINGY), STINGY.possibleChanges(false, false)); }
        @Test void extraStingy(){ assertEquals(EnumSet.of(STINGY), EXTRA_STINGY.possibleChanges(false, false)); }
        @Test void oneTeamLeftWithoutCutChangesNothing(){
            for(ManagementStyle style : values())
                assertEquals(style.possibleChanges(false, false), style.possibleChanges(false, true), style.name());
        }
    }

    @Nested
    class AfterCutChanges{
        @Test void recklessNeedsOneTeamLeft(){
            assertEquals(none(), RECKLESS.possibleChanges(true, false));
            assertEquals(EnumSet.of(EXTRA_STINGY), RECKLESS.possibleChanges(true, true));
        }
        @Test void questionableGainsStrategic(){
            assertEquals(EnumSet.of(RECKLESS, NEUTRAL, STRATEGIC), QUESTIONABLE.possibleChanges(true, false));
            assertEquals(EnumSet.of(RECKLESS, NEUTRAL, STRATEGIC), QUESTIONABLE.possibleChanges(true, true));
        }
        @Test void strategicGainsCautious(){
            assertEquals(EnumSet.of(CAUTIOUS), STRATEGIC.possibleChanges(true, false));
            assertEquals(EnumSet.of(CAUTIOUS), STRATEGIC.possibleChanges(true, true));
        }
        @Test void othersUnaffectedByCut(){
            for(ManagementStyle style : EnumSet.of(NEUTRAL, CAUTIOUS, PESSIMISTIC, STINGY, EXTRA_STINGY)){
                assertEquals(style.possibleChanges(false, false), style.possibleChanges(true, false), style.name());
                assertEquals(style.possibleChanges(false, false), style.possibleChanges(true, true), style.name());
            }
        }
        @Test void noStyleCanStayTheSame(){
            for(ManagementStyle style : values())
                for(boolean cut : new boolean[]{false, true})
                    for(boolean one : new boolean[]{false, true})
                        assertFalse(style.canChangeTo(style, cut, one), style.name());
        }
    }

    @Test void canChangeToMatchesPossibleChanges(){
        assertTrue(NEUTRAL.canChangeTo(CAUTIOUS, false, false));
        assertFalse(NEUTRAL.canChangeTo(STINGY, false, false));
    }
    @Test void returnedSetIsACopy(){
        NEUTRAL.possibleChanges(false, false).clear();
        assertEquals(EnumSet.of(QUESTIONABLE, CAUTIOUS), NEUTRAL.possibleChanges(false, false));
    }
}
