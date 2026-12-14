package io.rollingstart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 2.0, Organization mode: who the player is. Their owner, organization and money live with
// everyone else's in Owners; this says which one they are, how they run things (also between
// organizations) and whether they've stopped. readyMade: the universe is a Quick Start waiting
// for them to found their organization.
public final class Player {
    private final long ownerId;
    private final boolean readyMade;
    private ManagementStyle style;
    private boolean retired;
    private StartingMoney startingMoney;   // until they found their organization in a universe they build; null once it's theirs

    Player(long ownerId, ManagementStyle style, boolean readyMade, boolean retired, StartingMoney startingMoney){
        if(style == null)
            throw new IllegalArgumentException("Choose a management style");
        this.ownerId = ownerId;
        this.style = style;
        this.readyMade = readyMade;
        this.retired = retired;
        this.startingMoney = startingMoney;
    }
    void moneySettled(){
        startingMoney = null;
    }
    void changeStyle(ManagementStyle style){
        if(style == null)
            throw new IllegalArgumentException("Choose a management style");
        this.style = style;
    }
    void retire(){
        retired = true;
    }

    // ---------------------------------------------------------------- selling, and who they were before

    private SaleOffer saleOffer;                             // the latest, whatever came of it
    private final List<Long> earlierOwners = new ArrayList<>();   // everyone they've been before, oldest first

    void offered(SaleOffer offer){
        saleOffer = offer;
    }
    void wasBefore(List<Long> owners){
        earlierOwners.addAll(owners);
    }
    // Choices about an organization they no longer have
    void leftOrganization(){
        standIns.clear();
        resting.clear();
        academyTargets.clear();
        academyAsked = null;
        reserveTargets.clear();
        engineersRefused.clear();
    }
    public Optional<SaleOffer> getSaleOffer(){ return Optional.ofNullable(saleOffer); }
    public List<Long> getEarlierOwners(){ return List.copyOf(earlierOwners); }

    // ---------------------------------------------------------------- what they decide themselves

    private final Set<StaffArea> areas = EnumSet.noneOf(StaffArea.class);   // the rest is their staff's
    private final Map<Long, List<Long>> standIns = new LinkedHashMap<>();    // team, then drivers in the order they're called on
    private final Set<Long> resting = new LinkedHashSet<>();                 // left out of their next race
    private final List<Long> academyTargets = new ArrayList<>();             // this offseason, best first

    private List<Long> academyAsked;                                         // who was on that list, once they have answered; else null
    private final Map<Long, List<Long>> reserveTargets = new LinkedHashMap<>();   // this offseason, by team, best first

    void run(StaffArea area, boolean themselves){
        if(themselves)
            areas.add(area);
        else
            areas.remove(area);
    }
    void chooseStandIns(long teamId, List<Long> drivers){
        standIns.put(teamId, List.copyOf(drivers));
    }
    void rest(long driverId, boolean rested){
        if(rested)
            resting.add(driverId);
        else
            resting.remove(driverId);
    }
    void chooseAcademyTargets(List<Long> drivers){
        academyTargets.clear();
        academyTargets.addAll(drivers);
    }

    void academyAnswered(List<Long> asked){
        academyAsked = asked == null ? null : List.copyOf(asked);
    }

    void chooseReserves(long teamId, List<Long> drivers){
        reserveTargets.put(teamId, List.copyOf(drivers));
    }
    void reservesDone(){
        reserveTargets.clear();
    }

    private final Set<Long> engineersRefused = new LinkedHashSet<>();   // this offseason

    void engineerRefused(long engineerId){
        engineersRefused.add(engineerId);
    }
    void engineersDone(){
        engineersRefused.clear();
    }
    public Set<Long> getEngineersRefused(){ return Collections.unmodifiableSet(engineersRefused); }

    public boolean runs(StaffArea area){ return areas.contains(area); }
    public Set<StaffArea> getAreas(){ return Set.copyOf(areas); }
    public Map<Long, List<Long>> getStandIns(){ return Collections.unmodifiableMap(standIns); }
    public Set<Long> getResting(){ return Collections.unmodifiableSet(resting); }
    public Optional<List<Long>> getAcademyAsked(){ return Optional.ofNullable(academyAsked); }
    public List<Long> getAcademyTargets(){ return List.copyOf(academyTargets); }

    public Map<Long, List<Long>> getReserveTargets(){ return Collections.unmodifiableMap(reserveTargets); }

    public long getOwnerId(){ return ownerId; }
    public ManagementStyle getStyle(){ return style; }
    public boolean isReadyMade(){ return readyMade; }
    public boolean isRetired(){ return retired; }
    public Optional<StartingMoney> getStartingMoney(){ return Optional.ofNullable(startingMoney); }
}
