package io.rollingstart;

// 2.0: what one organization paid another for a driver under contract, in the offseason before `season`
public record Buyout(int season, long driverId, long fromTeamId, long toTeamId, long amount) {
    public Buyout {
        if(amount <= 0)
            throw new IllegalArgumentException("A buyout must cost something");
    }
}
