package io.rollingstart;

// 2.1: a team that changed hands in the offseason before `season`, and what its new owner paid.
// It keeps its ID, results, drivers, engineers and car, and races on under a new name.
public record TeamSale(int season, long teamId, long fromOrganizationId, long toOrganizationId, long price) {
    public TeamSale {
        if(price < 0)
            throw new IllegalArgumentException("A price must not be negative");
        if(fromOrganizationId == toOrganizationId)
            throw new IllegalArgumentException("A team is sold to another organization");
    }
}
