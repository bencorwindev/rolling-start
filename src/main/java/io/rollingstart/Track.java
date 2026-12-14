package io.rollingstart;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// A circuit. Its length and type determine its lap time (speeds per type live
// in Rules). Tracks can be fictional; home races (track country = driver or team
// nationality) are cosmetic only.
//
// 1.3: a track can be renamed and reconfigured (country, type, length) between seasons.
// Earlier names and layouts are kept with the last season they were used in, so past
// races keep the track as it was; changes in setup simply replace them. A track that has
// never been on a calendar can be removed.
//
// 1.4: a track can have several layouts (Indianapolis: the oval and the road course). Each
// layout is a Track of its own, raced and kept like any other, that points to its main
// track and adds its layout name to the main track's: "Indianapolis Motor Speedway (Road
// Course)". Its own name stays underneath, so it can be made a separate track again.
public class Track {
    private final long id;
    private final NameHistory name;
    private Layout current;
    private final List<EarlierLayout> earlier = new ArrayList<>();   // oldest first
    private Track main;          // 1.4: the track this is a layout of, null for a main track
    private String layoutName;   // 1.4: always set for a layout; a main track's own layout may have one too

    // A track's configuration
    public record Layout(Nationality country, TrackType trackType, int lengthMetres) {
        public Layout {
            if(country == null)
                throw new IllegalArgumentException("Country must not be null");
            if(trackType == null)
                throw new IllegalArgumentException("Track type must not be null");
            if(lengthMetres < 1)
                throw new IllegalArgumentException("Length must be at least 1 metre");
        }
    }

    // A configuration and the last season it was used in
    public record EarlierLayout(int lastSeason, Nationality country, TrackType trackType, int lengthMetres) {
        Layout layout(){
            return new Layout(country, trackType, lengthMetres);
        }
    }

    // Length is stored in metres; inputs in km go through Distances.kmToMetres
    Track(long id, String name, Nationality country, TrackType trackType, int lengthMetres){
        this.id = id;
        this.name = new NameHistory(name);
        this.current = new Layout(country, trackType, lengthMetres);
    }

    void rename(String newName, Integer lastSeason){
        name.rename(newName, lastSeason);
    }

    // lastSeason is the final season of the old layout, or null to replace it outright (setup).
    // Changing twice before a season replaces the newer layout; changing back drops it.
    void changeLayout(Layout layout, Integer lastSeason){
        if(layout == null)
            throw new IllegalArgumentException("Layout must not be null");
        if(layout.equals(current))
            throw new IllegalArgumentException(getName() + " already has that country, type and length");
        EarlierLayout last = earlier.isEmpty() ? null : earlier.get(earlier.size() - 1);
        if(lastSeason != null && last != null && last.lastSeason() == lastSeason && last.layout().equals(layout))
            earlier.remove(earlier.size() - 1);
        else if(lastSeason != null && (last == null || last.lastSeason() < lastSeason))
            earlier.add(new EarlierLayout(lastSeason, current.country(), current.trackType(), current.lengthMetres()));
        current = layout;
    }

    // 1.3: what the track is built for (a circuit unless set otherwise); see Discipline.racesAt
    private Discipline discipline = Discipline.CAR;

    void changeDiscipline(Discipline discipline){
        this.discipline = Discipline.orCar(discipline);
    }

    public Discipline getDiscipline(){
        return discipline;
    }

    // 2.0: the chance of rain on a race day: its country's, unless one was set. Layouts share it.
    private Double rainChance;

    void changeRainChance(Double chance){
        if(chance != null && !(chance >= 0 && chance <= 1))
            throw new IllegalArgumentException("The chance of rain must be from 0 to 100%");
        rainChance = chance;
    }

    public double getRainChance(){
        Track at = getMain();
        return at.rainChance == null ? Climate.rainChance(at.getCountry()) : at.rainChance;
    }
    Double ownRainChance(){
        return rainChance;
    }

    // 1.4: null main makes it a separate track. World checks who may join whom.
    void joinTo(Track mainTrack, String newLayoutName){
        if(mainTrack != null && (newLayoutName == null || newLayoutName.isBlank()))
            throw new IllegalArgumentException("A layout needs a name");
        main = mainTrack;
        nameLayout(newLayoutName);
    }

    void nameLayout(String newName){
        if(main != null && (newName == null || newName.isBlank()))
            throw new IllegalArgumentException("A layout needs a name");
        layoutName = newName == null || newName.isBlank() ? null : newName.strip();
    }

    public boolean isLayout(){
        return main != null;
    }

    // The track this is a layout of, or itself
    public Track getMain(){
        return main == null ? this : main;
    }

    public Optional<String> getLayoutName(){
        return Optional.ofNullable(layoutName);
    }

    // The name it has (or would have) as a track of its own
    public String getOwnName(){
        return name.current();
    }

    // Loading
    void restoreHistory(List<EarlierName> names, List<EarlierLayout> layouts){
        name.restore(names);
        earlier.clear();
        int previous = Integer.MIN_VALUE;
        for(EarlierLayout e : layouts == null ? List.<EarlierLayout>of() : layouts){
            if(e.lastSeason() <= previous)
                throw new IllegalArgumentException("Earlier layouts must be in order of season");
            e.layout();   // checked
            previous = e.lastSeason();
            earlier.add(e);
        }
    }

    // The layout used in a season: the earliest earlier layout still in use then, else the current one
    public Layout layout(int season){
        for(EarlierLayout e : earlier)
            if(season <= e.lastSeason())
                return e.layout();
        return current;
    }

    @Override
    public String toString(){
        return getName() + " (ID: " + id + ", " + current.country().getDisplayName() + ", " + current.trackType() + ", " + Distances.formatKm(current.lengthMetres())
            + (discipline == Discipline.CAR ? "" : ", " + discipline.getTrackName()) + ")";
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

    // Accessor methods below; without a season they give the current name and layout
    public long getId(){
        return id;
    }
    public String getName(){
        return main == null ? name.current() : main.getName() + " (" + layoutName + ")";
    }
    public String getName(int season){
        return main == null ? name.in(season) : main.getName(season) + " (" + layoutName + ")";
    }
    public List<EarlierName> getEarlierNames(){
        return name.earlier();
    }
    public List<EarlierLayout> getEarlierLayouts(){
        return List.copyOf(earlier);
    }
    public Nationality getCountry(){
        return current.country();
    }
    public TrackType getTrackType(){
        return current.trackType();
    }
    public int getLengthMetres(){
        return current.lengthMetres();
    }
    public Nationality getCountry(int season){
        return layout(season).country();
    }
    public TrackType getTrackType(int season){
        return layout(season).trackType();
    }
    public int getLengthMetres(int season){
        return layout(season).lengthMetres();
    }
}
