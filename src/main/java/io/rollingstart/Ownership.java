package io.rollingstart;

// 2.0: an owner's time with an organization, both seasons included; endSeason, ended and
// lastStyle are null while it lasts. An organization sold or closed before the owner's first
// season ends in the season before it. price is what they paid for it.
public record Ownership(long id, long organizationId, long ownerId, int startSeason, Start start, long price, Integer endSeason, End ended, ManagementStyle lastStyle) {
    public enum Start { FIRST, FOUNDED, INHERITED, BOUGHT, RESCUED }   // FIRST: the first on record; RESCUED: bought in debt
    public enum End { RETIRED, SOLD, SOLD_IN_DEBT, CLOSED }

    public Ownership {
        if(start == null || price < 0)
            throw new IllegalArgumentException("An ownership needs a start and a price");
        if((endSeason == null) != (ended == null) || (endSeason == null) != (lastStyle == null))
            throw new IllegalArgumentException("An ownership has ended or it hasn't");
        if(endSeason != null && endSeason < startSeason - 1)
            throw new IllegalArgumentException("An ownership can't end before it starts");
    }

    public boolean current(){
        return endSeason == null;
    }
    public boolean covers(int season){
        return season >= startSeason && (endSeason == null || season <= endSeason);
    }
    Ownership end(int season, End reason, ManagementStyle style){
        return new Ownership(id, organizationId, ownerId, startSeason, start, price, season, reason, style);
    }
}
