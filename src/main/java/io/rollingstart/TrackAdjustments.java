package io.rollingstart;

import java.util.EnumMap;

public class TrackAdjustments {
    static final double LIMIT = 0.3;   // the most any adjustment can be, either way

    private final EnumMap<TrackType, Double> adjustments;

    private TrackAdjustments(EnumMap<TrackType, Double> adjustments){
        this.adjustments = adjustments;
    }

    // 2.0: a car's track strengths, to the hundredth (drivers' are to the tenth). The road
    // adjustment makes the three add up to 0.
    public static TrackAdjustments ofCar(double oval, double street){
        double o = Math.round(oval * 100.0) / 100.0, s = Math.round(street * 100.0) / 100.0;
        double r = Math.round(-(o + s) * 100.0) / 100.0;
        if(!(Math.abs(o) <= LIMIT && Math.abs(s) <= LIMIT && Math.abs(r) <= LIMIT))
            throw new IllegalArgumentException("Track strengths must be within 0.3 of zero");
        EnumMap<TrackType, Double> adjustments = new EnumMap<>(TrackType.class);
        adjustments.put(TrackType.OVAL, o + 0.0);   // + 0.0 turns -0.0 into 0.0, so equal strengths are equal
        adjustments.put(TrackType.STREET, s + 0.0);
        adjustments.put(TrackType.ROAD, r + 0.0);
        return new TrackAdjustments(adjustments);
    }

    public TrackAdjustments(double ovalAdjustment, double streetAdjustment) {
        EnumMap<TrackType, Double> adjustments = new EnumMap<>(TrackType.class);
        adjustments.put(TrackType.OVAL, Math.round(ovalAdjustment*10.0)/10.0);
        adjustments.put(TrackType.STREET, Math.round(streetAdjustment*10.0)/10.0);
        if((Math.abs(Math.round((adjustments.get(TrackType.OVAL) + adjustments.get(TrackType.STREET))*10.0)/10.0) > 0.3) || Math.abs(adjustments.get(TrackType.OVAL)) > 0.3 || Math.abs(adjustments.get(TrackType.STREET)) > 0.3)
            throw new IllegalArgumentException("The sum of the adjustments must be less than or equal to 0.3 and no individual adjustment can have an absolute value greater than 0.3");
        else
            adjustments.put(TrackType.ROAD, Math.round((0.0 - (adjustments.get(TrackType.OVAL) + adjustments.get(TrackType.STREET)))*10.0)/10.0);
        this.adjustments = adjustments;
    }

    public Double getAdjustment(TrackType trackType) {
        return this.adjustments.get(trackType);
    }

    // Average adjustment across a calendar's track types, so a car or driver suited
    // to the most common type gains the most. Used for expected position.
    public double calendarWeightedAdjustment(java.util.List<TrackType> calendarTrackTypes){
        if(calendarTrackTypes == null || calendarTrackTypes.isEmpty())
            throw new IllegalArgumentException("Calendar must not be empty");
        double total = 0;
        for(TrackType type : calendarTrackTypes){
            if(type == null)
                throw new IllegalArgumentException("Calendar cannot contain null values");
            total += adjustments.get(type);
        }
        return Math.round(total / calendarTrackTypes.size() * 1000.0) / 1000.0;
    }

    public boolean validAdjustments(){
        // Compare in tenths: summing doubles like 0.1 + 0.2 - 0.3 leaves a tiny nonzero remainder
        return Math.round((adjustments.get(TrackType.ROAD) + adjustments.get(TrackType.OVAL) + adjustments.get(TrackType.STREET)) * 10.0) == 0;
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        TrackAdjustments trackAdjustments = (TrackAdjustments) obj;
        return this.adjustments.equals(trackAdjustments.adjustments);
    }

    @Override 
    public int hashCode() {
        return (int) (Math.round(adjustments.get(TrackType.OVAL) * 100) + Math.round(adjustments.get(TrackType.STREET) * 10));
    }
}
