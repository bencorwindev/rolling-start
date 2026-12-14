package io.rollingstart;

import java.util.Optional;

// 2.0: a powertrain one organization builds for one series, or the series' independent
// supplier's (no organization). Performance and reliability run from 0 to 3 like car parts.
// Electric or not is fixed: a series that changes over gets new powertrains.
public class Powertrain {
    private final long id;
    private final long seriesId;
    private final Long organizationId;   // null: the independent supplier
    private final boolean electric;
    private final int firstSeason;
    private int lastSeason;              // 0 while it's still made
    private double performance;
    private double reliability;

    Powertrain(long id, long seriesId, Long organizationId, boolean electric, int firstSeason, double performance, double reliability){
        this.id = id;
        this.seriesId = seriesId;
        this.organizationId = organizationId;
        this.electric = electric;
        this.firstSeason = firstSeason;
        change(performance, reliability);
    }

    void change(double newPerformance, double newReliability){
        performance = Math.round(CarParts.clamp(newPerformance) * 1000.0) / 1000.0;
        reliability = Math.round(CarParts.clamp(newReliability) * 1000.0) / 1000.0;
    }

    // lastSeason: the last season it could be raced (the one before its first if it never was)
    void retire(int lastSeason){
        this.lastSeason = lastSeason;
    }

    public long getId(){
        return id;
    }
    public long getSeriesId(){
        return seriesId;
    }
    public Optional<Long> getOrganizationId(){
        return Optional.ofNullable(organizationId);
    }
    public boolean isIndependent(){
        return organizationId == null;
    }
    public boolean isElectric(){
        return electric;
    }
    public int getFirstSeason(){
        return firstSeason;
    }
    public int getLastSeason(){
        return lastSeason;
    }
    public boolean isActive(){
        return lastSeason == 0;
    }
    public double getPerformance(){
        return performance;
    }
    public double getReliability(){
        return reliability;
    }
}
