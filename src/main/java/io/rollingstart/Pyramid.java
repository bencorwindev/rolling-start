package io.rollingstart;

import java.util.List;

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
    private final NameHistory name;
    private final double prestige;

    // Prestige never changes: the market, money and the Hall of Fame all rest on it
    Pyramid(long ID, String name, double prestige){
        this.ID = ID;
        this.name = new NameHistory(name);
        double newPrestige = Math.round(prestige*100.0)/100.0;
        if(newPrestige < 0.01)
            throw new IllegalArgumentException("Prestige must be a value between 0.01 and 1, inclusive");
        else if(newPrestige > 1.0)
            throw new IllegalArgumentException("Prestige must be a value between 0.01 and 1, inclusive");
        else
            this.prestige = newPrestige;
    }

    // lastSeason is the old name's final season, or null to replace it outright (setup)
    void rename(String newName, Integer lastSeason){
        name.rename(newName, lastSeason);
    }

    void restoreEarlierNames(List<EarlierName> earlier){
        name.restore(earlier);
    }

    public long getID(){
        return ID;
    }
    // The current name
    public String getName(){
        return name.current();
    }
    // The name the pyramid used in a season
    public String getName(int season){
        return name.in(season);
    }
    public List<EarlierName> getEarlierNames(){
        return name.earlier();
    }
    public double getPrestige(){
        return prestige;
    }

    @Override
    public String toString(){
        return getName() + " (ID: " + ID + ", Prestige: " + prestige + ")";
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
