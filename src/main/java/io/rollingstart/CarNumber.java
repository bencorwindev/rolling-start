package io.rollingstart;

// The number a driver races under in one series for one season. Assigned before
// the season starts (or when signing mid-season); World keeps numbers unique within
// a series and season. A driver's own number is their latest one other than 1.
public final class CarNumber {
    public static final int USUAL_MAX = 99;     // what a series hands out
    public static final int MAX_NUMBER = 999;   // 1.3.1: for series with more race seats than 2-99 can number
    private final long id;
    private final int season;
    private final long seriesId;
    private final long driverId;
    private final int number;

    CarNumber(long id, int season, long seriesId, long driverId, int number){
        if(number < 1 || number > MAX_NUMBER)
            throw new IllegalArgumentException("Car numbers run from 1 to " + MAX_NUMBER);
        this.id = id;
        this.season = season;
        this.seriesId = seriesId;
        this.driverId = driverId;
        this.number = number;
    }

    public long getId(){ return id; }
    public int getSeason(){ return season; }
    public long getSeriesId(){ return seriesId; }
    public long getDriverId(){ return driverId; }
    public int getNumber(){ return number; }

    @Override public boolean equals(Object o){
        return o instanceof CarNumber other && other.id == id;
    }
    @Override public int hashCode(){
        return Long.hashCode(id);
    }
    @Override public String toString(){
        return "#" + number + ": driver " + driverId + ", series " + seriesId + ", " + season;
    }
}
