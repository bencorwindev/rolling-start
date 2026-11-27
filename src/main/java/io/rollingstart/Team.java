package io.rollingstart;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class Team {
    private final String name;
    private final long id;
    private final long seriesId;
    private final long organizationId;
    private TeamStatus status;
    private final Nationality nationality;
    private final int firstSeason;
    private int foldedSeason;
    private double rating;
    private TrackAdjustments trackAdjustments;
    
    Team(String name, long id, long seriesId, long organizationId, TeamStatus status, Nationality nationality, int firstSeason, int foldedSeason, double rating, TrackAdjustments trackAdjustments){
        if(name != null && !name.isEmpty())
            this.name = name;
        else
            throw new IllegalArgumentException("Name must not be empty");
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

    void changeTrackAdjustments(TrackAdjustments newAdjustments){
        if(newAdjustments != null)
            trackAdjustments = newAdjustments;
        else if(newAdjustments == null)
            throw new IllegalArgumentException("Track adjustments must not be null");
    }

    @Override 

    public String toString(){
        return name + ", ID: " + id + ", Series ID: " + seriesId + ", Organization ID: " + organizationId + ", Status: " + status + ", Nationality: " + nationality + ", First Season: " + firstSeason + ", Folded Season: " + foldedSeason + ", Rating: " + rating;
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
    public String getName(){
        return name;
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
