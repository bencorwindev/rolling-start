package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class OrganizationTest {
    private static Organization active(ManagementStyle style){
        return new Organization(1, "Org A", OrganizationStatus.ACTIVE, 2010, 0, style, 1_000_000);
    }
    private static Organization active(){
        return active(ManagementStyle.NEUTRAL);
    }

    @Test void validInputs(){
        Organization org = active();
        assertEquals(1, org.getId());
        assertEquals("Org A", org.getName());
        assertEquals(OrganizationStatus.ACTIVE, org.getStatus());
        assertTrue(org.isActive());
        assertEquals(2010, org.getFoundedSeason());
        assertEquals(ManagementStyle.NEUTRAL, org.getManagementStyle());
        assertEquals(1_000_000, org.getBalance());
    }
    @Test void invalidNameEmpty(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Organization(1, "", OrganizationStatus.ACTIVE, 2010, 0, ManagementStyle.NEUTRAL, 0);
        });
        assertEquals("Name must not be empty", exception.getMessage());
    }
    @Test void invalidNameNull(){
        assertThrows(IllegalArgumentException.class, () -> {
            new Organization(1, null, OrganizationStatus.ACTIVE, 2010, 0, ManagementStyle.NEUTRAL, 0);
        });
    }
    @Test void invalidStatus(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Organization(1, "Org A", null, 2010, 0, ManagementStyle.NEUTRAL, 0);
        });
        assertEquals("Status must not be null", exception.getMessage());
    }
    @Test void invalidManagementStyle(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Organization(1, "Org A", OrganizationStatus.ACTIVE, 2010, 0, null, 0);
        });
        assertEquals("Management style must not be null", exception.getMessage());
    }
    @Test void negativeStartingBalanceAllowed(){
        Organization org = new Organization(1, "Org A", OrganizationStatus.ACTIVE, 2010, 0, ManagementStyle.NEUTRAL, -500_000);
        assertEquals(-500_000, org.getBalance());
    }

    @Test void adjustBalanceIncome(){
        Organization org = active();
        org.adjustBalance(250_000);
        assertEquals(1_250_000, org.getBalance());
    }
    @Test void adjustBalanceIntoDebt(){
        Organization org = active();
        org.adjustBalance(-1_500_000);
        assertEquals(-500_000, org.getBalance());
    }
    @Test void adjustBalanceOverflowThrows(){
        Organization org = new Organization(1, "Org A", OrganizationStatus.ACTIVE, 2010, 0, ManagementStyle.NEUTRAL, Long.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> org.adjustBalance(1));
    }

    @Test void allowedStyleChange(){
        Organization org = active();
        org.changeManagementStyle(ManagementStyle.CAUTIOUS, false, false, 2026);
        assertEquals(ManagementStyle.CAUTIOUS, org.getManagementStyle());
    }
    @Test void disallowedStyleChange(){
        Organization org = active();
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            org.changeManagementStyle(ManagementStyle.STINGY, false, false, 2026);
        });
        assertEquals("Neutral cannot change to Stingy", exception.getMessage());
        assertEquals(ManagementStyle.NEUTRAL, org.getManagementStyle());
    }
    @Test void strategicNeedsCut(){
        Organization org = active(ManagementStyle.STRATEGIC);
        assertThrows(IllegalArgumentException.class, () -> org.changeManagementStyle(ManagementStyle.CAUTIOUS, false, false, 2026));
        org.changeManagementStyle(ManagementStyle.CAUTIOUS, true, false, 2026);
        assertEquals(ManagementStyle.CAUTIOUS, org.getManagementStyle());
    }
    @Test void recklessToExtraStingyAfterCutToOneTeam(){
        Organization org = active(ManagementStyle.RECKLESS);
        assertThrows(IllegalArgumentException.class, () -> org.changeManagementStyle(ManagementStyle.EXTRA_STINGY, true, false, 2026));
        org.changeManagementStyle(ManagementStyle.EXTRA_STINGY, true, true, 2026);
        assertEquals(ManagementStyle.EXTRA_STINGY, org.getManagementStyle());
    }
    @Test void oneStyleChangePerSeason(){
        Organization org = active();
        org.changeManagementStyle(ManagementStyle.CAUTIOUS, false, false, 2026);
        Exception exception = assertThrows(IllegalStateException.class, () -> org.changeManagementStyle(ManagementStyle.NEUTRAL, false, false, 2026));
        assertEquals("Organization " + org.getId() + " has already changed management style for 2026", exception.getMessage());
        org.changeManagementStyle(ManagementStyle.NEUTRAL, false, false, 2027);
        assertEquals(2027, org.getLastStyleChangeSeason());
    }
    @Test void nullStyleChange(){
        assertThrows(IllegalArgumentException.class, () -> active().changeManagementStyle(null, false, false, 2026));
    }

    @Test void deactivate(){
        Organization org = active();
        org.deactivate(2025);
        assertEquals(OrganizationStatus.INACTIVE, org.getStatus());
        assertFalse(org.isActive());
        assertEquals(2025, org.getInactiveSeason());
    }
    @Test void inactiveCannotBeDeactivatedAgain(){
        Organization org = active();
        org.deactivate(2025);
        assertThrows(IllegalStateException.class, () -> org.deactivate(2026));
        assertEquals(2025, org.getInactiveSeason());
    }
    @Test void inactiveCannotAdjustBalance(){
        Organization org = active();
        org.deactivate(2025);
        assertThrows(IllegalStateException.class, () -> org.adjustBalance(100));
        assertEquals(1_000_000, org.getBalance());
    }
    @Test void inactiveCannotChangeStyle(){
        Organization org = active();
        org.deactivate(2025);
        assertThrows(IllegalStateException.class, () -> org.changeManagementStyle(ManagementStyle.CAUTIOUS, false, false, 2026));
    }
    @Test void loadedInactiveIsInactive(){
        Organization org = new Organization(1, "Org A", OrganizationStatus.INACTIVE, 2010, 2020, ManagementStyle.STINGY, -2_000_000);
        assertFalse(org.isActive());
        assertThrows(IllegalStateException.class, () -> org.adjustBalance(100));
    }

    @Test void toStringContents(){
        assertEquals("Org A, ID: 1, Status: ACTIVE, Founded Season: 2010, Inactive Season: 0, Management: Neutral, Balance: $1000000", active().toString());
    }
    @Test void equalsAndHashCodeSameIdDifferentFields(){
        Organization org1 = active();
        Organization org2 = new Organization(1, "Org B", OrganizationStatus.INACTIVE, 1999, 2005, ManagementStyle.STINGY, 0);
        assertEquals(org1, org2);
        assertEquals(org1.hashCode(), org2.hashCode());
    }
    @Test void notEqualDifferentId(){
        Organization org2 = new Organization(2, "Org A", OrganizationStatus.ACTIVE, 2010, 0, ManagementStyle.NEUTRAL, 1_000_000);
        assertNotEquals(active(), org2);
    }
}
