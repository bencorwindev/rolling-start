package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

public class TrackTest {
    private static Track valid(){
        return new Track(1, "Lakeside Circuit", Nationality.CAN, TrackType.ROAD, 4500);
    }

    @Test void validInputs(){
        Track track = valid();
        assertEquals(1, track.getId());
        assertEquals("Lakeside Circuit", track.getName());
        assertEquals(Nationality.CAN, track.getCountry());
        assertEquals(TrackType.ROAD, track.getTrackType());
        assertEquals(4500, track.getLengthMetres());
    }
    @Test void invalidNameEmpty(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Track(1, "", Nationality.CAN, TrackType.ROAD, 4500);
        });
        assertEquals("Name must not be empty", exception.getMessage());
    }
    @Test void invalidNameNull(){
        assertThrows(IllegalArgumentException.class, () -> new Track(1, null, Nationality.CAN, TrackType.ROAD, 4500));
    }
    @Test void invalidCountry(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Track(1, "Lakeside Circuit", null, TrackType.ROAD, 4500);
        });
        assertEquals("Country must not be null", exception.getMessage());
    }
    @Test void invalidTrackType(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Track(1, "Lakeside Circuit", Nationality.CAN, null, 4500);
        });
        assertEquals("Track type must not be null", exception.getMessage());
    }
    @Test void lengthZero(){
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            new Track(1, "Lakeside Circuit", Nationality.CAN, TrackType.ROAD, 0);
        });
        assertEquals("Length must be at least 1 metre", exception.getMessage());
    }
    @Test void lengthOneMetre(){
        assertEquals(1, new Track(1, "Lakeside Circuit", Nationality.CAN, TrackType.ROAD, 1).getLengthMetres());
    }
    @Test void toStringContents(){
        assertEquals("Lakeside Circuit (ID: 1, Canada, ROAD, 4.5 km)", valid().toString());
    }
    @Test void equalsAndHashCodeSameIdDifferentFields(){
        Track other = new Track(1, "Harbor Streets", Nationality.MCO, TrackType.STREET, 4500);
        assertEquals(valid(), other);
        assertEquals(valid().hashCode(), other.hashCode());
    }
    @Test void notEqualDifferentId(){
        assertNotEquals(valid(), new Track(2, "Lakeside Circuit", Nationality.CAN, TrackType.ROAD, 4500));
    }
}
