package io.rollingstart;

import java.util.Optional;

// 2.0: a person who owns, or owned, an organization. Some raced first (driverId), some took over
// from a parent. Their management style is their organization's (see Owners.styleOf).
public final class Owner {
    private final long id;
    private final Gender gender;
    private final Long driverId;
    private final Long parentId;
    private String name;
    private int yearOfBirth;
    private Nationality nationality;
    private long fortune;

    Owner(long id, String name, int yearOfBirth, Nationality nationality, Gender gender, Long driverId, Long parentId, long fortune){
        if(gender == null)
            throw new IllegalArgumentException("An owner needs a gender");
        this.id = id;
        this.gender = gender;
        this.driverId = driverId;
        this.parentId = parentId;
        describe(name, yearOfBirth, nationality);
        changeFortune(fortune);
    }

    void describe(String name, int yearOfBirth, Nationality nationality){
        if(name == null || name.isBlank())
            throw new IllegalArgumentException("An owner needs a name");
        if(nationality == null)
            throw new IllegalArgumentException("An owner needs a nationality");
        this.name = name.strip();
        this.yearOfBirth = yearOfBirth;
        this.nationality = nationality;
    }
    void changeFortune(long fortune){
        if(fortune < 0)
            throw new IllegalArgumentException("An owner's fortune must not be negative");
        this.fortune = fortune;
    }

    public long getId(){ return id; }
    public String getName(){ return name; }
    public int getYearOfBirth(){ return yearOfBirth; }
    public int ageIn(int season){ return season - yearOfBirth; }
    public Nationality getNationality(){ return nationality; }
    public Gender getGender(){ return gender; }
    public Optional<Long> getDriverId(){ return Optional.ofNullable(driverId); }   // who they were as a driver
    public Optional<Long> getParentId(){ return Optional.ofNullable(parentId); }   // the owner they took over from, if family
    public long getFortune(){ return fortune; }   // their own money, apart from the organization's balance
}
