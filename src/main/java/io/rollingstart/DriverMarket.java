package io.rollingstart;

import java.util.List;

// 2.0, Organization mode: where the driver market stands while the player runs it, in offseason
// step 10. round is the one being prepared; past the last, the player fills any seats they have
// left (2.1), and then only their choice of reserves remains. seed fixes each team's and driver's opinions, so a
// career saved between rounds carries on the same.
//   leading     the best offer each driver without a contract has so far
//   pending     the player's offers for this round
//   approaches  offers to the player's own drivers, which they can answer before this round
//   settled     the player's drivers who have stayed after an answer (asked once an offseason)
//   tried       offers other teams have already made
//   events      what the last round meant for the player
public record DriverMarket(long seed, int round, List<Bid> leading, List<Bid> pending, List<Approach> approaches, List<Long> settled, List<Tried> tried, List<Event> events) {
    public record Bid(long driverId, long teamId, long salary, int seasons, long buyout) {
        public long cost(){
            return salary + buyout;
        }
    }
    // match: the pay the player offers the driver to stay, null for no answer
    public record Approach(Bid bid, Long match) {}
    public record Tried(long teamId, long driverId) {}
    public enum Kind { OUTBID, REFUSED, SIGNED, LEFT, STAYED, STAFF }   // STAFF (2.1): signed by the player's staff for a seat left open, for amount a year
    // otherTeamId: who beat the offer, who they stay with, or who they left for or came from; null for nobody
    public record Event(Kind kind, long driverId, long ownTeamId, Long otherTeamId, long amount) {}

    public DriverMarket {
        leading = List.copyOf(leading);
        pending = List.copyOf(pending);
        approaches = List.copyOf(approaches);
        settled = List.copyOf(settled);
        tried = List.copyOf(tried);
        events = List.copyOf(events);
    }
    public static DriverMarket open(long seed){
        return new DriverMarket(seed, 1, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }
    public DriverMarket withOffers(List<Bid> leading, List<Bid> pending, List<Approach> approaches){
        return new DriverMarket(seed, round, leading, pending, approaches, settled, tried, events);
    }
}
