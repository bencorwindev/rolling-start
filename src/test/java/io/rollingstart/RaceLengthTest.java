package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

public class RaceLengthTest {
    @Test void setLaps(){
        assertEquals(200, RaceLength.laps(200).lapsFor(4023));
        assertEquals(200, RaceLength.laps(200).lapsFor(800));
    }
    @Test void distanceRoundsUpToWholeLaps(){
        // 305 km at a 5,303 m track: 57.5 laps, run as 58
        assertEquals(58, RaceLength.distance(305_000).lapsFor(5_303));
    }
    @Test void distanceExactMultiple(){
        assertEquals(60, RaceLength.distance(300_000).lapsFor(5_000));
    }
    @Test void distanceShorterThanOneLap(){
        assertEquals(1, RaceLength.distance(1_000).lapsFor(5_000));
    }
    @Test void invalidTrackLength(){
        assertThrows(IllegalArgumentException.class, () -> RaceLength.distance(305_000).lapsFor(0));
    }
    @Test void invalidValue(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> RaceLength.laps(0));
        assertEquals("Race length must be at least 1", e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> RaceLength.distance(-5));
    }
    @Test void nullKind(){
        assertThrows(IllegalArgumentException.class, () -> new RaceLength(null, 10));
    }
    @Test void largeDistanceNoOverflow(){
        assertEquals(Integer.MAX_VALUE, RaceLength.distance(Integer.MAX_VALUE).lapsFor(1));
        assertEquals(Integer.MAX_VALUE / 2 + 1, RaceLength.distance(Integer.MAX_VALUE).lapsFor(2));
    }
    @Test void distanceFromKm(){
        assertEquals(RaceLength.distance(305_000), RaceLength.distanceKm(305));
        assertEquals(RaceLength.distance(260_520), RaceLength.distanceKm(260.52));
        assertThrows(IllegalArgumentException.class, () -> RaceLength.distanceKm(0));
    }
    @Test void toStringContents(){
        assertEquals("50 laps", RaceLength.laps(50).toString());
        assertEquals("305 km", RaceLength.distance(305_000).toString());
        assertEquals("6 hours", RaceLength.hours(6).toString());
        assertEquals("1 hour", RaceLength.hours(1).toString());
        assertEquals("2 h 30 min", RaceLength.hours(2.5).toString());
        assertEquals("45 minutes", RaceLength.minutes(45).toString());
    }
    // A timed race runs the whole laps an average leader fits in its time
    @Test void timedRacesRunTheLapsThatFit(){
        assertEquals(252, RaceLength.hours(6).lapsFor(5_000, 5_000 / (210 / 3.6) * 1000));   // 6 hours of 85.7 s laps, ending on the hour
        assertEquals(251, RaceLength.hours(6).lapsFor(5_000, 85_715));
        assertEquals(1, RaceLength.minutes(1).lapsFor(5_000, 120_000));       // always at least one lap
        assertEquals(200, RaceLength.laps(200).lapsFor(4_000, 50_000));       // laps and distance ignore lap time
        assertEquals(60, RaceLength.distance(300_000).lapsFor(5_000, 50_000));
    }
    @Test void timedRacesNeedTheLapTime(){
        Exception e = assertThrows(IllegalArgumentException.class, () -> RaceLength.hours(6).lapsFor(5_000));
        assertEquals("A timed race needs the average lap time", e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> RaceLength.hours(6).lapsFor(5_000, 0));
        assertEquals(RaceLength.minutes(360), RaceLength.hours(6));
    }
}
