package io.rollingstart;

// A one-off entry (1.2): a team from another series runs one car with one of its own race
// drivers in a race open to guests, on a weekend its own series doesn't race. The guest
// scores points for the driver and the team in that series like anyone else.
public record GuestEntry(long id, int season, int round, long seriesId, long teamId, long driverId) {
    public GuestEntry {
        if(round < 1)
            throw new IllegalArgumentException("Round must be at least 1");
    }
}
