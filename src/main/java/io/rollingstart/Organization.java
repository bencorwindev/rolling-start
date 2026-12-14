package io.rollingstart;

import java.util.List;

// Owns teams and academies and keeps a running USD balance.
// Not stored here, per "store facts, calculate the rest": its teams (World looks
// them up by organization ID), its debt threshold (from its active teams' tiers),
// its usable budget (balance minus committed salaries) and its academy members
// (from contracts). The starting balance for new organizations will come from Rules.
public class Organization {
    private final long id;
    private final NameHistory name;
    private final int foundedSeason;
    private OrganizationStatus status;
    private int inactiveSeason;
    private ManagementStyle managementStyle;
    private long balance;
    private int lastStyleChangeSeason;   // 0 = never changed

    Organization(long id, String name, OrganizationStatus status, int foundedSeason, int inactiveSeason, ManagementStyle managementStyle, long balance){
        this.id = id;
        this.name = new NameHistory(name);
        if(status == null)
            throw new IllegalArgumentException("Status must not be null");
        this.status = status;
        this.foundedSeason = foundedSeason;
        this.inactiveSeason = inactiveSeason;
        if(managementStyle == null)
            throw new IllegalArgumentException("Management style must not be null");
        this.managementStyle = managementStyle;
        this.balance = balance;
    }

    // Adds income (positive) or subtracts spending (negative). The balance may go negative.
    void adjustBalance(long amount){
        requireActive();
        balance = Math.addExact(balance, amount);
    }

    // Offseason management change, one step per offseason. season is the season
    // the new style first applies to; only changes allowed by ManagementStyle are accepted.
    void changeManagementStyle(ManagementStyle newStyle, boolean afterCut, boolean oneTeamLeft, int season){
        requireActive();
        if(newStyle == null)
            throw new IllegalArgumentException("Management style must not be null");
        if(lastStyleChangeSeason == season)
            throw new IllegalStateException("Organization " + id + " has already changed management style for " + season);
        if(!managementStyle.canChangeTo(newStyle, afterCut, oneTeamLeft))
            throw new IllegalArgumentException(managementStyle.getDisplayName() + " cannot change to " + newStyle.getDisplayName());
        managementStyle = newStyle;
        lastStyleChangeSeason = season;
    }

    // A new owner brings their own style (2.0)
    void takeStyle(ManagementStyle style, int season){
        requireActive();
        managementStyle = style;
        lastStyleChangeSeason = season;
    }

    // Loading a save only
    void restoreLastStyleChangeSeason(int season){
        lastStyleChangeSeason = season;
    }

    // Permanent: an organization with no active teams never returns
    void deactivate(int season){
        requireActive();
        inactiveSeason = season;
        status = OrganizationStatus.INACTIVE;
    }

    public boolean isActive(){
        return status == OrganizationStatus.ACTIVE;
    }

    private void requireActive(){
        if(status == OrganizationStatus.INACTIVE)
            throw new IllegalStateException("Organization " + id + " is inactive");
    }

    @Override
    public String toString(){
        return getName() + ", ID: " + id + ", Status: " + status + ", Founded Season: " + foundedSeason + ", Inactive Season: " + inactiveSeason + ", Management: " + managementStyle.getDisplayName() + ", Balance: $" + balance;
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        Organization organization = (Organization) obj;
        return this.id == organization.getId();
    }
    @Override
    public int hashCode(){
        return Long.hashCode(id);
    }

    // Accessor methods below
    public long getId(){
        return id;
    }
    // The current name
    public String getName(){
        return name.current();
    }
    // The name used in a season
    public String getName(int season){
        return name.in(season);
    }
    public List<EarlierName> getEarlierNames(){
        return name.earlier();
    }

    // lastSeason is the old name's final season, or null to replace it outright (setup)
    void rename(String newName, Integer lastSeason){
        name.rename(newName, lastSeason);
    }

    void restoreEarlierNames(List<EarlierName> earlier){
        name.restore(earlier);
    }
    public OrganizationStatus getStatus(){
        return status;
    }
    public int getFoundedSeason(){
        return foundedSeason;
    }
    public int getInactiveSeason(){
        return inactiveSeason;
    }
    public ManagementStyle getManagementStyle(){
        return managementStyle;
    }
    public long getBalance(){
        return balance;
    }
    public int getLastStyleChangeSeason(){
        return lastStyleChangeSeason;
    }
}
