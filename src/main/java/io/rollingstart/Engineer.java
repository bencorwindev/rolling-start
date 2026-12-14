package io.rollingstart;

import java.util.Optional;

// 2.0: a race engineer. Some raced first (driverId). Skills run from 0 to 3 to the thousandth
// and stay hidden: strategy picks tyres and stops, reactions answer what happens in a race.
public final class Engineer {
    private final long id;
    private final String name;
    private final int yearOfBirth;
    private final Nationality nationality;
    private final Gender gender;
    private final Long driverId;
    private final int firstSeason;
    private double strategy;
    private double reactions;
    private Integer lastSeason;   // null until they retire

    Engineer(long id, String name, int yearOfBirth, Nationality nationality, Gender gender, Long driverId, int firstSeason, double strategy, double reactions){
        if(name == null || name.isBlank())
            throw new IllegalArgumentException("An engineer needs a name");
        if(nationality == null || gender == null)
            throw new IllegalArgumentException("An engineer needs a nationality and gender");
        if(firstSeason - yearOfBirth < 18)
            throw new IllegalArgumentException("An engineer must be an adult");
        this.id = id;
        this.name = name;
        this.yearOfBirth = yearOfBirth;
        this.nationality = nationality;
        this.gender = gender;
        this.driverId = driverId;
        this.firstSeason = firstSeason;
        changeSkills(strategy, reactions);
    }

    void changeSkills(double strategy, double reactions){
        this.strategy = Math.round(CarParts.clamp(strategy) * 1000.0) / 1000.0;
        this.reactions = Math.round(CarParts.clamp(reactions) * 1000.0) / 1000.0;
    }
    void retire(int lastSeason){
        this.lastSeason = lastSeason;
    }

    public long getId(){ return id; }
    public String getName(){ return name; }
    public int getYearOfBirth(){ return yearOfBirth; }
    public int ageIn(int season){ return season - yearOfBirth; }
    public Nationality getNationality(){ return nationality; }
    public Gender getGender(){ return gender; }
    public Optional<Long> getDriverId(){ return Optional.ofNullable(driverId); }   // who they were as a driver
    public int getFirstSeason(){ return firstSeason; }
    public double getStrategy(){ return strategy; }
    public double getReactions(){ return reactions; }
    public boolean isActive(){ return lastSeason == null; }
    public Optional<Integer> getLastSeason(){ return Optional.ofNullable(lastSeason); }
}
