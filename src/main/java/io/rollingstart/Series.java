package io.rollingstart;

// A championship within a pyramid. Created only by the user; series never fold
// and never change pyramid, tier or cars per team. Rules that involve other
// series (one tier-1 series per pyramid, no tier gaps, valid scoring system ID)
// and the Rules minimum for minTeams are checked by World, not here.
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
    private final String name;
    private final long pyramidId;
    private final int tier;
    private final int carsPerTeam;
    private final int minTeams;
    private final int maxTeams;
    private long scoringSystemId;

    Series(long id, String name, long pyramidId, int tier, int carsPerTeam, int minTeams, int maxTeams, long scoringSystemId){
        this.id = id;
        if(name == null || name.isEmpty())
            throw new IllegalArgumentException("Name must not be empty");
        this.name = name;
        this.pyramidId = pyramidId;
        if(tier < 1)
            throw new IllegalArgumentException("Tier must be at least 1");
        this.tier = tier;
        if(carsPerTeam < 1)
            throw new IllegalArgumentException("Cars per team must be at least 1");
        this.carsPerTeam = carsPerTeam;
        if(minTeams < 1)
            throw new IllegalArgumentException("Minimum teams must be at least 1");
        this.minTeams = minTeams;
        if(maxTeams < minTeams)
            throw new IllegalArgumentException("Maximum teams must be at least the minimum teams");
        this.maxTeams = maxTeams;
        this.scoringSystemId = scoringSystemId;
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
        return name + " (ID: " + id + ", Pyramid ID: " + pyramidId + ", Tier: " + tier + ", Cars per team: " + carsPerTeam + ", Teams: " + minTeams + "-" + maxTeams + ", Scoring system ID: " + scoringSystemId + ")";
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
    public String getName(){
        return name;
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
