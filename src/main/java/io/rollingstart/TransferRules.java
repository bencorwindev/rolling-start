package io.rollingstart;

// 2.0: taking a driver who is under contract, and the market in rounds.
//
// A driver who leaves one organization for another's better seat between seasons is paid for by
// the new one: newDeal x the whole contract if it starts next season (signed this offseason, or
// during the season just played), otherwise oldDeal x the pay left on it. Nobody can make an
// offer whose buyout they can't afford.
//
// When the player runs the driver market it takes `rounds` rounds, in each of which a team tries
// for up to `tries` drivers per open seat. Pay above a driver's ask counts too, up to payCap x the
// ask: each ask more is worth overpaid to them, on the scale of MarketEngine.seatValue.
public record TransferRules(int rounds, int tries, double newDeal, double oldDeal, double payCap, double overpaid) {
    public TransferRules {
        if(rounds < 2 || tries < 1)
            throw new IllegalArgumentException("The market needs at least two rounds and a try a seat");
        if(!(newDeal >= 0 && oldDeal >= 0 && payCap >= 1 && overpaid >= 0))
            throw new IllegalArgumentException("Invalid buyout rules");
    }
    public static TransferRules defaults(){
        return new TransferRules(5, 3, 2, 1, 2.5, 0.5);
    }
    public TransferRules withoutBuyouts(){
        return new TransferRules(rounds, tries, 0, 0, payCap, overpaid);
    }
}
