package io.rollingstart;

// A circuit. Its length and type determine its lap time (speeds per type live
// in Rules). Tracks can be fictional; home races (track country = driver or team
// nationality) are cosmetic only. Tracks are never removed: an unused track
// simply stops appearing on calendars.
public class Track {
    private final long id;
    private final String name;
    private final Nationality country;
    private final TrackType trackType;
    private final int lengthMetres;

    // Length is stored in metres; inputs in km go through Distances.kmToMetres
    Track(long id, String name, Nationality country, TrackType trackType, int lengthMetres){
        this.id = id;
        if(name == null || name.isEmpty())
            throw new IllegalArgumentException("Name must not be empty");
        this.name = name;
        if(country == null)
            throw new IllegalArgumentException("Country must not be null");
        this.country = country;
        if(trackType == null)
            throw new IllegalArgumentException("Track type must not be null");
        this.trackType = trackType;
        if(lengthMetres < 1)
            throw new IllegalArgumentException("Length must be at least 1 metre");
        this.lengthMetres = lengthMetres;
    }

    @Override
    public String toString(){
        return name + " (ID: " + id + ", " + country.getDisplayName() + ", " + trackType + ", " + Distances.formatKm(lengthMetres) + ")";
    }

    @Override
    public boolean equals(Object obj){
        if(obj == null || (this.getClass() != obj.getClass()))
            return false;
        Track track = (Track) obj;
        return this.id == track.getId();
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
    public Nationality getCountry(){
        return country;
    }
    public TrackType getTrackType(){
        return trackType;
    }
    public int getLengthMetres(){
        return lengthMetres;
    }
}
