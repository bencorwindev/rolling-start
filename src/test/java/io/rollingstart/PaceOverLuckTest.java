package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.RaceSimulator;
import java.util.Random;
import org.junit.jupiter.api.Test;

// 1.3.1: race pace counts for more against luck (Ben: closer to reality, with room for upsets).
// Scores are (rollBase + roll) × the car's rating; the roll alone still decides the status.
public class PaceOverLuckTest {
    @Test void aRollCountsForTheBasePlusItself(){
        assertEquals(350, RaceRules.defaults().scoreRoll(50));
        RaceRules r = RaceRules.defaults();
        assertEquals(50, new RaceRules(r.dieSides(), r.dnqMaxRoll(), r.gridBonusMaxPercent(), r.raceRolls(), r.dnfReferenceKm(), r.maxDnfRolls(), 0).scoreRoll(50));
        assertThrows(IllegalArgumentException.class,
            () -> new RaceRules(r.dieSides(), r.dnqMaxRoll(), r.gridBonusMaxPercent(), r.raceRolls(), r.dnfReferenceKm(), r.maxDnfRolls(), -1));
    }

    @Test void aSimulatedRaceScoresWithTheBase(){
        TestWorld w = TestWorld.withRulesAsGiven(Rules.defaults());
        w.signFullGrid();
        w.start(1);
        w.defaultLineups();
        RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(3))).runRace(w.world, w.formula.getId());   // recorded, so the World's checks agree
        for(RaceEntry e : result.getEntries()){
            double rating = e.driverRating() + e.driverTrackAdjustment() + e.teamRating() + e.teamTrackAdjustment();
            assertEquals(Math.round((300 + e.qualifyingRoll()) * rating * 100) / 100.0, e.qualifyingScore(), 0.011);
        }
    }

    // Equal drivers; team 0's car is 1.5 against 1.3 for team 2. Over 300 races the faster car wins
    // clearly more often with the base than without, but not every time.
    @Test void theFasterCarWinsMoreButNotAlways(){
        int classic = fasterCarWins(TestWorld.classicRolls(Rules.defaults()));
        int now = fasterCarWins(Rules.defaults());
        assertTrue(now >= classic + 15, now + " vs " + classic);   // team 0 has two of the six cars
        assertTrue(now < 300, "the slowest car still wins sometimes");
    }

    private static int fasterCarWins(Rules rules){
        int wins = 0;
        Random random = new Random(11);
        for(int race = 0; race < 300; race++){
            TestWorld w = TestWorld.withRulesAsGiven(rules, 1.5, 1.5, 1.5, 1.5, 1.5, 1.5);
            w.signFullGrid();
            w.start(1);
            w.defaultLineups();
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(random.nextLong()))).runRace(w.world, w.formula.getId());
            if(result.winner().isPresent() && result.winner().get().teamId() == w.t(0))
                wins++;
        }
        return wins;
    }
}
