package io.rollingstart;

import java.util.List;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class Team {
    private final NameHistory name;
    private final long id;
    private final long seriesId;
    private long organizationId;           // now; see also sales
    private final List<TeamSale> sales = new java.util.ArrayList<>();   // 2.1: oldest first
    private TeamStatus status;
    private Nationality nationality;   // 2.1: now; a buyer may change it in the offseason they buy the team
    private final List<EarlierNationality> earlierNationalities = new java.util.ArrayList<>();   // 2.1: oldest first
    private final int firstSeason;
    private int foldedSeason;
    private boolean shutDown;   // folded by the commissioner rather than cut for money
    private double rating;
    private TrackAdjustments trackAdjustments;
    private CarParts carParts;    // 2.0: rating and trackAdjustments follow from these and the powertrain (World.refreshCar)
    private Long powertrainId;    // null: none yet, or a spec series (the common, average one)

    Team(String name, long id, long seriesId, long organizationId, TeamStatus status, Nationality nationality, int firstSeason, int foldedSeason, double rating, TrackAdjustments trackAdjustments){
        this.name = new NameHistory(name);
        this.id = id;
        this.seriesId = seriesId;
        this.organizationId = organizationId;
        if(trackAdjustments != null)
            this.trackAdjustments = trackAdjustments;
        else
            throw new IllegalArgumentException("Track adjustments must not be null");
        this.status = status;
        if(nationality != null)
            this.nationality = nationality;
        else
            throw new IllegalArgumentException("Nationality must not be null");
        this.firstSeason = firstSeason;
        this.foldedSeason = foldedSeason;
        double newRating = BigDecimal.valueOf(rating).setScale(2, RoundingMode.HALF_UP).doubleValue();
        if(newRating <= 2.5 && newRating >= 0.5)
            this.rating = newRating;
        else
            throw new IllegalArgumentException("Rating must be between 0.5 and 2.5, inclusive");
    }

    // Changes the team's status
    void changeStatus(TeamStatus newStatus){
        if(status != TeamStatus.FOLDED && newStatus != TeamStatus.FOLDED)
            status = newStatus;
    }

    //Folds the team: sets the folded season, and changes the status to folded
    void foldTeam(int foldSeason){
        foldedSeason = foldSeason;
        status = TeamStatus.FOLDED;
    }

    // Folds the team by the commissioner's order
    void shutDown(int foldSeason){
        foldTeam(foldSeason);
        shutDown = true;
    }

    void restoreShutDown(boolean shutDown){
        this.shutDown = shutDown && status == TeamStatus.FOLDED;
    }

    // True if the commissioner shut the team down (false for a cut or fold over money)
    public boolean isShutDown(){
        return shutDown;
    }

    // Changes the rating if the new rating is valid
    void changeRating(double newRating){
        double roundedNewRating = BigDecimal.valueOf(newRating).setScale(2, RoundingMode.HALF_UP).doubleValue();
        if(roundedNewRating > 2.5)
            rating = 2.5;
        else if(roundedNewRating < 0.5)
            rating = 0.5;
        else
            rating = roundedNewRating;
    }

    public double effectiveRating(TrackType track){
        return Math.round((this.rating + trackAdjustments.getAdjustment(track))*100.0)/100.0;
    }

    private double pitCrew = TeamRatingSnapshot.AVERAGE_CREW;   // 2.0: 0 to 3, to the thousandth

    void changePitCrew(double rating){
        pitCrew = Math.round(CarParts.clamp(rating) * 1000.0) / 1000.0;
    }

    public double getPitCrew(){
        return pitCrew;
    }

    private double facilities = TeamRatingSnapshot.AVERAGE_CREW;   // 2.0: what its drivers train with, 0 to 3, to the thousandth

    void changeFacilities(double rating){
        facilities = Math.round(CarParts.clamp(rating) * 1000.0) / 1000.0;
    }
    public double getFacilities(){
        return facilities;
    }

    void changeCar(CarParts parts, Long powertrainId){
        carParts = parts;
        this.powertrainId = powertrainId;
    }

    public CarParts getCarParts(){
        return carParts;
    }
    public java.util.Optional<Long> getPowertrainId(){
        return java.util.Optional.ofNullable(powertrainId);
    }

    void changeTrackAdjustments(TrackAdjustments newAdjustments){
        if(newAdjustments != null)
            trackAdjustments = newAdjustments;
        else if(newAdjustments == null)
            throw new IllegalArgumentException("Track adjustments must not be null");
    }

    @Override 

    public String toString(){
        return getName() + ", ID: " + id + ", Series ID: " + seriesId + ", Organization ID: " + organizationId + ", Status: " + status + ", Nationality: " + nationality + ", First Season: " + firstSeason + ", Folded Season: " + foldedSeason + ", Rating: " + rating;
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        Team team = (Team) obj;
        return this.id == team.getId();
    }
    @Override
    public int hashCode(){
        return Long.hashCode(id);
    }

    //Accessor methods below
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
    public long getId(){
        return id;
    }
    public long getSeriesId(){
        return seriesId;
    }
    public long getOrganizationId(){
        return organizationId;
    }
    // 2.1: whose it was in a season
    public long getOrganizationId(int season){
        for(TeamSale sale : sales)
            if(season < sale.season())
                return sale.fromOrganizationId();
        return organizationId;
    }
    public List<TeamSale> getSales(){
        return java.util.Collections.unmodifiableList(sales);
    }
    void sold(TeamSale sale){
        if(sale.teamId() != id || sale.fromOrganizationId() != organizationId || (!sales.isEmpty() && sales.get(sales.size() - 1).season() >= sale.season()))
            throw new IllegalArgumentException("This sale doesn't follow from " + getName() + "'s owners so far");
        sales.add(sale);
        organizationId = sale.toOrganizationId();
    }
    // Loading: organizationId is already the latest owner's
    void restoreSales(List<TeamSale> saved){
        for(int i = 0; i < saved.size(); i++)
            if((i > 0 && (saved.get(i).season() <= saved.get(i - 1).season() || saved.get(i).fromOrganizationId() != saved.get(i - 1).toOrganizationId()))
                    || (i == saved.size() - 1 && saved.get(i).toOrganizationId() != organizationId))
                throw new IllegalArgumentException("Team " + id + "'s sales don't lead to its owner");
        sales.clear();
        sales.addAll(saved);
    }
    public TeamStatus getStatus(){
        return status;
    }
    public Nationality getNationality(){
        return nationality;
    }
    // 2.1: the flag it raced under in a season
    public Nationality getNationality(int season){
        for(EarlierNationality e : earlierNationalities)
            if(season <= e.lastSeason())
                return e.nationality();
        return nationality;
    }
    public List<EarlierNationality> getEarlierNationalities(){
        return List.copyOf(earlierNationalities);
    }
    // lastSeason is the old flag's final season. Changing twice before a season replaces the newer
    // flag rather than recording it, and changing back forgets the change.
    void changeNationality(Nationality newNationality, int lastSeason){
        if(newNationality == null)
            throw new IllegalArgumentException("Nationality must not be null");
        if(newNationality == nationality)
            return;
        EarlierNationality last = earlierNationalities.isEmpty() ? null : earlierNationalities.get(earlierNationalities.size() - 1);
        if(last != null && last.lastSeason() == lastSeason && last.nationality() == newNationality)
            earlierNationalities.remove(earlierNationalities.size() - 1);
        else if(last == null || last.lastSeason() < lastSeason)
            earlierNationalities.add(new EarlierNationality(nationality, lastSeason));
        nationality = newNationality;
    }
    void restoreEarlierNationalities(List<EarlierNationality> saved){
        earlierNationalities.clear();
        int previous = Integer.MIN_VALUE;
        for(EarlierNationality e : saved == null ? List.<EarlierNationality>of() : saved){
            if(e.lastSeason() <= previous)
                throw new IllegalArgumentException("Earlier nationalities must be in order of season");
            previous = e.lastSeason();
            earlierNationalities.add(e);
        }
    }
    public double getRating(){
        return rating;
    }
    public int getFirstSeason(){
        return firstSeason;
    }
    public int getFoldedSeason(){
        return foldedSeason;
    }
    public TrackAdjustments getTrackAdjustments(){
        return trackAdjustments;
    }
}
