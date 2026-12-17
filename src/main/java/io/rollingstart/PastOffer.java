package io.rollingstart;

// 2.1, Organization mode: an offer the player made in a driver market, and how it ended. season is
// the one it was for; round is when it was made (one past the last: while filling the seats left).
// otherTeamId: who beat it, or who the driver stayed with; null for nobody. STAFF: signed by the
// player's staff for a seat the player left open.
public record PastOffer(int season, int round, long driverId, long teamId, long salary, int seasons, long buyout, Result result, Long otherTeamId) {
    public enum Result { OUT, SIGNED, OUTBID, REFUSED, WITHDRAWN, CHANGED, STAFF }

    public PastOffer {
        if(result == null)
            throw new IllegalArgumentException("An offer needs a result");
    }
    PastOffer ended(Result how, Long other){
        return new PastOffer(season, round, driverId, teamId, salary, seasons, buyout, how, other);
    }
}
