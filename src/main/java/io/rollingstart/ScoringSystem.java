package io.rollingstart;

import java.util.List;

public class ScoringSystem {
    private final long id;
    private final String name;
    private final List<Integer> racePoints;
    private final int poleBonus;
    private final int fastestLapBonus;
    private final int fastestLapCutoff;
    private final List<Integer> stagePoints;   // by position at each stage's end (before the finish); empty for none
    private final List<Integer> qualifyingPoints;   // 2.1: by grid position, as IMSA's; empty for none
    private final int ledLapBonus;                  // 2.1: for leading at least one lap
    private final int mostLapsLedBonus;             // 2.1: for leading the most laps (everyone tied for it)

    ScoringSystem(long id, String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff) {
        this(id, name, racePoints, poleBonus, fastestLapBonus, fastestLapCutoff, List.of());
    }

    ScoringSystem(long id, String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff, List<Integer> stagePoints) {
        this(id, name, racePoints, poleBonus, fastestLapBonus, fastestLapCutoff, stagePoints, List.of(), 0, 0);
    }

    ScoringSystem(long id, String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff, List<Integer> stagePoints,
                  List<Integer> qualifyingPoints, int ledLapBonus, int mostLapsLedBonus) {
        this.id = id;
        if(name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Name cannot be null or empty");
        }
        else {
            this.name = name;
        }
        if(racePoints == null || racePoints.isEmpty()) {
            throw new IllegalArgumentException("Race points cannot be null or empty");
        }
        for(int p = 0; p < racePoints.size(); p++) {
            Integer points = racePoints.get(p);
            if(points == null) {
                throw new IllegalArgumentException("Race points cannot contain null values");
            }
            else if(points < 0) {
                throw new IllegalArgumentException("Race points cannot be negative");
            }
            else if(p > 0 && points > racePoints.get(p - 1)) {
                throw new IllegalArgumentException("Race points must be in descending order");
            }
        }
        this.racePoints = List.copyOf(racePoints);
        if(poleBonus < 0) {
            throw new IllegalArgumentException("Pole bonus cannot be negative");
        }
        this.poleBonus = poleBonus;
        if(fastestLapBonus < 0) {
            throw new IllegalArgumentException("Fastest lap bonus cannot be negative");
        }
        this.fastestLapBonus = fastestLapBonus;
        if(fastestLapCutoff < 0) {
            throw new IllegalArgumentException("Fastest lap cutoff cannot be negative");
        }
        this.fastestLapCutoff = fastestLapCutoff;
        if(stagePoints == null)
            throw new IllegalArgumentException("Stage points must not be null");
        for(int p = 0; p < stagePoints.size(); p++){
            Integer points = stagePoints.get(p);
            if(points == null)
                throw new IllegalArgumentException("Stage points cannot contain null values");
            if(points < 0)
                throw new IllegalArgumentException("Stage points cannot be negative");
            if(p > 0 && points > stagePoints.get(p - 1))
                throw new IllegalArgumentException("Stage points must be in descending order");
        }
        this.stagePoints = List.copyOf(stagePoints);
        this.qualifyingPoints = descending(qualifyingPoints, "Qualifying points");
        if(ledLapBonus < 0 || mostLapsLedBonus < 0)
            throw new IllegalArgumentException("Laps led bonuses cannot be negative");
        this.ledLapBonus = ledLapBonus;
        this.mostLapsLedBonus = mostLapsLedBonus;
    }

    private static List<Integer> descending(List<Integer> points, String what){
        if(points == null)
            throw new IllegalArgumentException(what + " must not be null");
        for(int p = 0; p < points.size(); p++){
            Integer value = points.get(p);
            if(value == null || value < 0)
                throw new IllegalArgumentException(what + " cannot be null or negative");
            if(p > 0 && value > points.get(p - 1))
                throw new IllegalArgumentException(what + " must be in descending order");
        }
        return List.copyOf(points);
    }

    // 2.1
    public List<Integer> getQualifyingPoints(){
        return qualifyingPoints;
    }
    public int qualifyingPointsForGrid(int gridPosition){
        if(gridPosition < 1)
            throw new IllegalArgumentException("Grid position must be greater than 0");
        return gridPosition > qualifyingPoints.size() ? 0 : qualifyingPoints.get(gridPosition - 1);
    }
    public int getLedLapBonus(){
        return ledLapBonus;
    }
    public int getMostLapsLedBonus(){
        return mostLapsLedBonus;
    }
    public boolean countsLapsLed(){
        return ledLapBonus > 0 || mostLapsLedBonus > 0;
    }
    // A car's points beyond its finishing position, pole, fastest lap and stages: qualifying and laps led
    public int extraPoints(java.util.OptionalInt gridPosition, java.util.OptionalInt lapsLed, int mostLapsLed){
        int points = gridPosition.isPresent() ? qualifyingPointsForGrid(gridPosition.getAsInt()) : 0;
        int led = lapsLed.orElse(0);
        if(led > 0)
            points += ledLapBonus + (led == mostLapsLed ? mostLapsLedBonus : 0);
        return points;
    }

    public List<Integer> getStagePoints(){
        return stagePoints;
    }

    public int stagePointsForPosition(int position){
        if(position < 1)
            throw new IllegalArgumentException("Position must be greater than 0");
        return position > stagePoints.size() ? 0 : stagePoints.get(position - 1);
    }

    public int pointsForPosition(int position){
        if(position < 1){
            throw new IllegalArgumentException("Position must be greater than 0");
        }
        else if(position > racePoints.size()){
            return 0;
        }
        else {
            return racePoints.get(position - 1);
        }
    }

    public long getId() {
        return id;
    }
    public String getName() {
        return name;
    }
    public List<Integer> getRacePoints() {
        return racePoints;
    }

    public int scoringPositions(){
        int count = 0;
        for(int points : racePoints){
            if(points > 0){
                count++;
            }
        }
        return count;
    }

    public int getPoleBonus() {
        return poleBonus;
    }
    public int getFastestLapBonus() {
        return fastestLapBonus;
    }
    public int getFastestLapCutoff() {
        return fastestLapCutoff;
    }
    public boolean isEligibleForFastestLap(int position){
        if(position < 1){
            return false;
        }
        return (fastestLapCutoff == 0) || (position <= fastestLapCutoff);
    }

    @Override
    public String toString(){
        StringBuilder racePointsStr = new StringBuilder();
        for(int i = 0; i < racePoints.size(); i++){
            if(i > 0){
                racePointsStr.append("-");
            }
            racePointsStr.append(racePoints.get(i));
        }
        return name + ": " + racePointsStr + ", pole +" + poleBonus + ", fastest lap +" + fastestLapBonus + " (cutoff: " + fastestLapCutoff + ")"
            + (qualifyingPoints.isEmpty() ? "" : ", qualifying " + qualifyingPoints) + (countsLapsLed() ? ", led a lap +" + ledLapBonus + ", most laps led +" + mostLapsLedBonus : "");
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || !(obj instanceof ScoringSystem)){
            return false;
        }
        ScoringSystem other = (ScoringSystem) obj;
        return this.id == other.id;
    }
    
    @Override
    public int hashCode() {
        return Long.hashCode(id);
    }
}
