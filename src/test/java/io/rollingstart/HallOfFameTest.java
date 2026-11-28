package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.HallOfFame;
import org.junit.jupiter.api.Test;

public class HallOfFameTest {
    private static Rules threshold(double value){
        Rules d = Rules.defaults();
        HallOfFameRules h = d.hallOfFame();
        return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(), d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(),
            new HallOfFameRules(h.championship(), h.win(), h.podium(), h.pole(), h.fastestLap(), value));
    }
    // One season of one round, driver 0 winning (and so champion)
    private static TestWorld oneSeason(Rules rules){
        TestWorld w = new TestWorld(rules);
        w.signFullGrid();
        w.start(1);
        w.runRound(0, 1, 2, 3, 4, 5);
        w.world.closeSeason(new FixedDiceRoller());
        return w;
    }

    @Test void weightsFollowPrestigeAndTier(){
        TestWorld w = new TestWorld();
        Series junior = w.addJunior();
        Pyramid second = w.world.addPyramid("Second", 0.5);
        Series other = w.world.addSeries("Other", second.getID(), 1, 2, 3, 5, w.simple.getId(), RaceLength.laps(10));
        assertEquals(1.0, HallOfFame.weight(w.world, w.formula.getId()), 1e-9);
        assertEquals(0.6, HallOfFame.weight(w.world, junior.getId()), 1e-9);
        assertEquals(0.5, HallOfFame.weight(w.world, other.getId()), 1e-9);
    }

    @Test void pointsFromResultsAndTitles(){
        TestWorld w = oneSeason(Rules.defaults());
        RaceResult race = w.world.resultsFor(YEAR, w.formula.getId()).get(0);
        RaceEntry winner = race.entryFor(w.d(0)).get();
        double expected = 3 + 15 + (winner.pole() ? 0.5 : 0) + (winner.fastestLap() ? 0.25 : 0);
        assertEquals(expected, HallOfFame.pointsOf(w.world, w.d(0)), 1e-9);
        RaceEntry second = race.entryFor(w.d(1)).get();
        assertEquals(1 + (second.pole() ? 0.5 : 0) + (second.fastestLap() ? 0.25 : 0), HallOfFame.pointsOf(w.world, w.d(1)), 1e-9);
        RaceEntry last = race.entryFor(w.d(5)).get();
        assertEquals((last.pole() ? 0.5 : 0) + (last.fastestLap() ? 0.25 : 0), HallOfFame.pointsOf(w.world, w.d(5)), 1e-9);
    }

    @Test void retiredDriversPastTheLineAreInducted(){
        TestWorld w = oneSeason(threshold(10));
        assertEquals(1, HallOfFame.watchList(w.world).size());   // driver 0, still racing
        assertTrue(HallOfFame.inductees(w.world).isEmpty());
        w.toStep(3);
        w.world.retireDriver(w.d(0));
        assertEquals(w.d(0), HallOfFame.inductees(w.world).get(0).driverId());
        assertEquals(YEAR, HallOfFame.inductees(w.world).get(0).inductedSeason());
        assertTrue(HallOfFame.watchList(w.world).isEmpty());
    }

    @Test void defaultsNeedACareer(){
        TestWorld w = oneSeason(Rules.defaults());
        assertTrue(HallOfFame.watchList(w.world).isEmpty());   // one title and a win is far short of 50
    }
}
