package io.rollingstart;

import java.util.List;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class Team {
    private final NameHistory name;
    private final long id;
    private final long seriesId;
    private final long organizationId;
    private TeamStatus status;
    private final Nationality nationality;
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
    public TeamStatus getStatus(){
        return status;
    }
    public Nationality getNationality(){
        return nationality;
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
