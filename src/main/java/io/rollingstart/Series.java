package io.rollingstart;

import java.util.List;

// A championship within a pyramid. Created only by the user; series never fold
// and never change pyramid or tier. Between seasons the user may rename it and
// change its cars per team, team limits, race length and scoring system. Rules
// that involve other series (one tier-1 series per pyramid, no tier gaps, valid
// scoring system ID), the Rules minimum for minTeams and when changes may happen
// are checked by World, not here.
public class Series {
    private String abbreviation = "XX";   // set by World when added

    // Two to six upper-case letters or digits; World keeps them unique
    public String getAbbreviation(){
        return abbreviation;
    }

    void changeAbbreviation(String newAbbreviation){
        if(!Labels.isAbbreviation(newAbbreviation))
            throw new IllegalArgumentException("An abbreviation is 2 to 6 letters or digits, A to Z and 0 to 9");
        abbreviation = newAbbreviation;
    }

    private final long id;
    private final NameHistory name;
    private final long pyramidId;
    private final int tier;
    private int carsPerTeam;
    private int minTeams;
    private int maxTeams;
    private long scoringSystemId;
    private RaceLength raceLength;
    private int stages = 1;
    private PlayoffFormat playoffs;   // null: no playoffs
    private int driversPerCar = 1;    // shared cars (1.1): each car's crew
    private Double specShare;         // spec series (1.3): null for none; else how much of each team's own rating still counts (0 to 1)

    // 2.0: safety cars and red flags, on unless switched off
    private boolean safetyCars = true;

    void changeSafetyCars(boolean safetyCars){
        this.safetyCars = safetyCars;
    }

    public boolean hasSafetyCars(){
        return safetyCars;
    }

    // 2.0: races with pit stops have tyres; null for none
    private TyreSupply tyres;

    void changeTyres(TyreSupply tyres){
        this.tyres = tyres;
    }

    public java.util.Optional<TyreSupply> getTyres(){
        return java.util.Optional.ofNullable(tyres);
    }

    // 2.0: electric powertrains, or not (as in saves from before 2.0)
    private boolean electric;

    // 2.1: only women race in it, in reserve or as guests too
    private boolean womenOnly;

    void changeWomenOnly(boolean womenOnly){
        this.womenOnly = womenOnly;
    }

    public boolean isWomenOnly(){
        return womenOnly;
    }

    void changeElectric(boolean electric){
        this.electric = electric;
    }

    public boolean isElectric(){
        return electric;
    }

    // A spec series: every team races the same car, so only specShare of each team's distance
    // from the common car counts (team operations), and no car has track specialties
    void changeSpec(Double share){
        requireSpecShare(share);
        specShare = share == null ? null : Math.round(share * 100.0) / 100.0;
        if(share == null)
            specLocked = false;
    }

    // 2.1: a spec series for good: its teams can't vote to build their own cars
    private boolean specLocked;

    void changeSpecLock(boolean locked){
        if(locked && specShare == null)
            throw new IllegalArgumentException("Only a spec series can be locked as spec");
        specLocked = locked;
    }

    public boolean isSpecLocked(){
        return specLocked;
    }

    public static void requireSpecShare(Double share){
        if(share != null && !(share >= 0 && share <= 1))
            throw new IllegalArgumentException("A spec series' team share must be from 0% to 100%");
    }

    public java.util.Optional<Double> getSpecShare(){
        return java.util.Optional.ofNullable(specShare);
    }

    public boolean isSpec(){
        return specShare != null;
    }

    // 1.3: cars, karts or motorbikes (null in older saves: cars). A class follows its series (World.discipline).
    private Discipline discipline;

    void changeDiscipline(Discipline discipline){
        this.discipline = discipline == Discipline.CAR ? null : discipline;
    }

    public Discipline getDiscipline(){
        return Discipline.orCar(discipline);
    }

    public static final int MAX_DRIVERS_PER_CAR = 3;

    void changeDriversPerCar(int drivers){
        if(drivers < 1 || drivers > MAX_DRIVERS_PER_CAR)
            throw new IllegalArgumentException("Drivers per car must be from 1 to " + MAX_DRIVERS_PER_CAR);
        driversPerCar = drivers;
    }

    public int getDriversPerCar(){
        return driversPerCar;
    }

    // Race seats per team: cars × drivers per car
    public int seatsPerTeam(){
        return carsPerTeam * driversPerCar;
    }

    // Classes (1.1): a class is a series of its own that races in its host series' races,
    // sharing its calendar, race lengths, scoring and stages, with its own teams, cars per
    // team and team limits. hostSeriesId is null for a series that isn't a class.
    private Long hostSeriesId;
    private String className;          // shown with the series name once it has classes (the host too)
    private double paceOffset;         // a class's lap time is this much slower than its host's (0.1 = 10%)

    void makeClassOf(long hostId, String name, double offset){
        if(hostId == id)
            throw new IllegalArgumentException("A series can't be a class of itself");
        hostSeriesId = hostId;
        nameClass(name);
        if(!(offset >= 0 && offset < 1))
            throw new IllegalArgumentException("Pace offset must be from 0% to below 100%");
        paceOffset = Math.round(offset * 1000.0) / 1000.0;
    }

    void nameClass(String name){
        if(name == null || name.isBlank())
            throw new IllegalArgumentException("A class needs a name");
        className = name.strip();
    }

    // A host whose last class was removed (setup only) goes back to having no class name
    void clearClassName(){
        if(isClass())
            throw new IllegalStateException("A class keeps its name");
        className = null;
    }

    public boolean isClass(){
        return hostSeriesId != null;
    }
    public java.util.Optional<Long> getHostSeriesId(){
        return java.util.Optional.ofNullable(hostSeriesId);
    }
    public java.util.Optional<String> getClassName(){
        return java.util.Optional.ofNullable(className);
    }
    public double getPaceOffset(){
        return paceOffset;
    }   // 1 = no stages; otherwise equal stages, with stage points at each end before the finish

    Series(long id, String name, long pyramidId, int tier, int carsPerTeam, int minTeams, int maxTeams, long scoringSystemId, RaceLength raceLength){
        this.id = id;
        this.name = new NameHistory(name);
        this.pyramidId = pyramidId;
        if(tier < 1)
            throw new IllegalArgumentException("Tier must be at least 1");
        this.tier = tier;
        changeCarsPerTeam(carsPerTeam);
        changeTeamLimits(minTeams, maxTeams);
        this.scoringSystemId = scoringSystemId;
        changeRaceLength(raceLength);
    }

    // lastSeason is the old name's final season, or null to replace it outright (setup)
    void rename(String newName, Integer lastSeason){
        name.rename(newName, lastSeason);
    }

    void restoreEarlierNames(List<EarlierName> earlier){
        name.restore(earlier);
    }

    void changeCarsPerTeam(int newCarsPerTeam){
        if(newCarsPerTeam < 1)
            throw new IllegalArgumentException("Cars per team must be at least 1");
        carsPerTeam = newCarsPerTeam;
    }

    void changeTeamLimits(int newMinTeams, int newMaxTeams){
        if(newMinTeams < 1)
            throw new IllegalArgumentException("Minimum teams must be at least 1");
        if(newMaxTeams < newMinTeams)
            throw new IllegalArgumentException("Maximum teams must be at least the minimum teams");
        minTeams = newMinTeams;
        maxTeams = newMaxTeams;
    }

    void changeStages(int newStages){
        if(newStages < 1 || newStages > MAX_STAGES)
            throw new IllegalArgumentException("Stages must be from 1 (none) to " + MAX_STAGES);
        stages = newStages;
    }

    public static final int MAX_STAGES = 25;   // 1.3.1: 21-stage races like a Grand Tour (Ben)

    void changePlayoffs(PlayoffFormat newPlayoffs){
        playoffs = newPlayoffs;
    }

    public java.util.Optional<PlayoffFormat> getPlayoffs(){
        return java.util.Optional.ofNullable(playoffs);
    }

    public int getStages(){
        return stages;
    }

    // The lap each stage before the finish ends on, for a race of totalLaps: equal stages,
    // rounded to whole laps (fewer stages if the race is too short to split)
    public static java.util.List<Integer> stageEndLaps(int stages, int totalLaps){
        java.util.List<Integer> ends = new java.util.ArrayList<>();
        for(int k = 1; k < stages; k++){
            int end = (int) Math.round((double) totalLaps * k / stages);
            if(end >= 1 && end < totalLaps && (ends.isEmpty() || end > ends.get(ends.size() - 1)))
                ends.add(end);
        }
        return java.util.List.copyOf(ends);
    }

    // Future races only; past results store their own lap counts
    void changeRaceLength(RaceLength newRaceLength){
        if(newRaceLength == null)
            throw new IllegalArgumentException("Race length must not be null");
        raceLength = newRaceLength;
    }

    // Switches the scoring system; World checks that the ID refers to a real scoring system
    void changeScoringSystem(long newScoringSystemId){
        scoringSystemId = newScoringSystemId;
    }

    public boolean isTopTier(){
        return tier == 1;
    }

    // Number of race seats in the series with a given number of teams
    public int seatsFor(int teamCount){
        if(teamCount < 0)
            throw new IllegalArgumentException("Team count must not be negative");
        return teamCount * carsPerTeam;
    }

    @Override
    public String toString(){
        return getName() + " (ID: " + id + ", Pyramid ID: " + pyramidId + ", Tier: " + tier + ", Cars per team: " + carsPerTeam + ", Teams: " + minTeams + "-" + maxTeams + ", Scoring system ID: " + scoringSystemId + ", Race length: " + raceLength + ")";
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        Series series = (Series) obj;
        return this.id == series.getId();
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
    // The name the series raced under in a season
    public String getName(int season){
        return name.in(season);
    }
    public List<EarlierName> getEarlierNames(){
        return name.earlier();
    }
    public RaceLength getRaceLength(){
        return raceLength;
    }
    public long getPyramidId(){
        return pyramidId;
    }
    public int getTier(){
        return tier;
    }
    public int getCarsPerTeam(){
        return carsPerTeam;
    }
    public int getMinTeams(){
        return minTeams;
    }
    public int getMaxTeams(){
        return maxTeams;
    }
    public long getScoringSystemId(){
        return scoringSystemId;
    }
}
