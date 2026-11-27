package io.rollingstart;

public class Pyramid {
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

    private final long ID;
    private final String name;
    private final double prestige;
    private RaceLength raceLength;

    Pyramid(long ID, String name, double prestige, RaceLength raceLength){
        this.ID = ID;
        if(name != null && !name.isEmpty())
            this.name = name;
        else
            throw new IllegalArgumentException("Name must not be empty");
        double newPrestige = Math.round(prestige*100.0)/100.0;
        if(newPrestige < 0.01)
            throw new IllegalArgumentException("Prestige must be a value between 0.01 and 1, inclusive");
        else if(newPrestige > 1.0)
            throw new IllegalArgumentException("Prestige must be a value between 0.01 and 1, inclusive");
        else
            this.prestige = newPrestige;
        if(raceLength == null)
            throw new IllegalArgumentException("Race length must not be null");
        this.raceLength = raceLength;
    }

    // Changes the race length rule for future races; past results store their own lap counts
    void changeRaceLength(RaceLength newRaceLength){
        if(newRaceLength == null)
            throw new IllegalArgumentException("Race length must not be null");
        raceLength = newRaceLength;
    }

    public long getID(){
        return ID;
    }
    public String getName(){
        return name;
    }
    public double getPrestige(){
        return prestige;
    }
    public RaceLength getRaceLength(){
        return raceLength;
    }

    @Override
    public String toString(){
        return name + " (ID: " + ID + ", Prestige: " + prestige + ", Race length: " + raceLength + ")";
    }

    @Override
    public boolean equals(Object obj){
        if(obj instanceof Pyramid){
            Pyramid other = (Pyramid) obj;
            return this.ID == other.ID;
        }
        return false;
    }
    @Override
    public int hashCode(){
        return Long.hashCode(ID);
    }
}
