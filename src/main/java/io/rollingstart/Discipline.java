package io.rollingstart;

// 1.3: what a series races and what a track is built for. A series is CAR unless set otherwise
// (a class follows its series); a track is a CAR circuit unless set otherwise.
//
// Tracks: car series race on circuits, kart series on kart tracks, and motorbike series on
// motorbike tracks or circuits (as bikes race at car circuits).
//
// Careers: karting feeds everything, so a driver who has only raced karts may race anything; once
// a driver has raced a car or a motorbike they never race a kart again, and cars and motorbikes
// are separate worlds: whoever has raced one never races the other.
public enum Discipline {
    CAR("Car", "circuit"),
    KART("Kart", "kart track"),
    MOTORBIKE("Motorbike", "motorbike track");

    private final String displayName;
    private final String trackName;

    Discipline(String displayName, String trackName){
        this.displayName = displayName;
        this.trackName = trackName;
    }

    public String getDisplayName(){
        return displayName;
    }

    // What a track of this discipline is called
    public String getTrackName(){
        return trackName;
    }

    // Whether a series of this discipline may race at a track built for the other
    public boolean racesAt(Discipline track){
        return this == track || (this == MOTORBIKE && track == CAR);
    }

    // Whether a driver who has held a race seat in a series of the other discipline may take one in this
    public boolean acceptsDriversFrom(Discipline held){
        return this == held || held == KART;
    }

    // Older saves have no discipline: a car series or circuit
    public static Discipline orCar(Discipline d){
        return d == null ? CAR : d;
    }
}
