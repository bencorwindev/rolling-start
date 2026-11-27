package io.rollingstart;

import java.util.List;

// An organization's settled season: each team's finances, the subsidies it paid
// toward academy drivers at outside teams, and its balance afterwards.
public record OrganizationFinances(long id, long organizationId, int season, List<TeamFinances> teams, long subsidiesPaid, long closingBalance) {
    public OrganizationFinances {
        if(teams == null || teams.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("Team finances must not be null");
        if(subsidiesPaid < 0)
            throw new IllegalArgumentException("Subsidies paid must not be negative");
        teams = List.copyOf(teams);
    }

    public long net(){
        long net = -subsidiesPaid;
        for(TeamFinances team : teams)
            net = Math.addExact(net, team.net());
        return net;
    }

    public boolean inDebt(){
        return closingBalance < 0;
    }
}
