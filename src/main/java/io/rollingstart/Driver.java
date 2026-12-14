package io.rollingstart;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class Driver{
    private final String name;
    private final long id;
    private final int yearOfBirth;
    private final Nationality nationality;
    private final Gender gender;
    private DriverStatus status;
    private double rating;
    private final int debutSeason;
    private int retiredSeason;
    private final TrackAdjustments trackAdjustments;
    private final boolean prodigy;
    private String code = "XXX";   // set by World when the driver is added

    Driver(String name, long id, int yearOfBirth, Nationality nationality, Gender gender, DriverStatus status, double rating, int debutSeason, int retiredSeason, TrackAdjustments trackAdjustments, boolean prodigy){
        if(name != null && !name.isEmpty())
            this.name = name;
        else
            throw new IllegalArgumentException("Name must not be empty");
        this.id = id;
        if(trackAdjustments != null)
            this.trackAdjustments = trackAdjustments;
        else
            throw new IllegalArgumentException("Track adjustments must not be null");
        if(nationality != null)
            this.nationality = nationality;
        else
            throw new IllegalArgumentException("Nationality must not be null");
        if(gender == null)
            throw new IllegalArgumentException("Gender must not be null");
        this.gender = gender;
        if(yearOfBirth < debutSeason){
            this.yearOfBirth = yearOfBirth;
            this.debutSeason = debutSeason;
        }
        else
            throw new IllegalArgumentException("Year of birth must come before debut season");
        this.status = status;
        double newRating = BigDecimal.valueOf(rating).setScale(2, RoundingMode.HALF_UP).doubleValue();
        if(newRating <= 2.5 && newRating >= 0.5)
            this.rating = newRating;
        else
            throw new IllegalArgumentException("Rating must be between 0.5 and 2.5, inclusive");
        this.retiredSeason = retiredSeason;
        this.prodigy = prodigy;
    }

    // Three upper-case letters, for timing tables; World keeps codes unique among active drivers
    public String getCode(){
        return code;
    }

    void changeCode(String newCode){
        if(!Labels.isDriverCode(newCode))
            throw new IllegalArgumentException("A driver code is three letters, A to Z");
        code = newCode;
    }

    // Changes the driver's status
    void changeStatus(DriverStatus newStatus){
        if(status != DriverStatus.RETIRED && newStatus != DriverStatus.RETIRED)
            status = newStatus;
    }

    // Returns the current age of the driver
    public int ageAtThisTime(int season){
        return season - yearOfBirth;
    }

    // Sets retirement season, also sets the status to retired
    void retireDriver(int retirementYear){
        retiredSeason = retirementYear;
        status = DriverStatus.RETIRED;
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
    @Override
    // For testing purposes mainly
    public String toString(){
        return (id + ": " + name + ", " + yearOfBirth + ", " + status + ", " + rating + ", " + debutSeason + ", " + retiredSeason);
    }

    // Returns true if driver ids are the same (same driver), false otherwise
    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        Driver driver = (Driver) obj;
        return this.id == driver.getId();
    }
    @Override
    public int hashCode(){
        return Long.hashCode(id);
    }

    // 2.0: what rain adds to or takes from the driver's rating, from -0.3 to 0.3 and mostly near 0.
    // It's theirs from birth, so it's worked out from who they are and drivers from before 2.0 have
    // one too. Hidden, like every rating.
    public double getWetSkill(){
        java.util.SplittableRandom random = new java.util.SplittableRandom((id * 31 + yearOfBirth) * 1_000_003L + name.hashCode());
        return Math.round((random.nextDouble() + random.nextDouble() - 1) * 0.3 * 1000.0) / 1000.0;
    }

    // Accessor methods below
    public String getName(){
        return name;
    }

    public long getId(){
        return id;
    }

    public int getYearOfBirth(){
        return yearOfBirth;
    }

    public Nationality getNationality(){
        return nationality;
    }
    
    public Gender getGender(){
        return gender;
    }

    public DriverStatus getStatus(){
        return status;
    }

    public double getRating(){
        return rating;
    }
    
    public int getDebutSeason(){
        return debutSeason;
    }

    public TrackAdjustments getTrackAdjustments(){
        return trackAdjustments;
    }

    public int getRetiredSeason(){
        return retiredSeason;
    }

    public boolean isProdigy(){
        return prodigy;
    }
}