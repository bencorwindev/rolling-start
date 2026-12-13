package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.Contenders;
import io.rollingstart.engine.Dynasties;
import io.rollingstart.engine.HallOfFame;
import io.rollingstart.engine.RookieClasses;
import java.util.List;
import org.junit.jupiter.api.Test;

public class DynastiesTest {
    // One-round seasons, each won by the given driver
    private static TestWorld seasons(int... winners){
        TestWorld w = new TestWorld();
        for(int i = 0; i < winners.length; i++){
            w.signFullGrid();
            w.start(1);
            w.runRound(order(w, winners[i]));
            w.world.closeSeason(new FixedDiceRoller());
        }
        return w;
    }

    private static long[] order(TestWorld w, int winner){
        long[] order = new long[6];
        order[0] = w.d(winner);
        for(int i = 0, at = 1; i < 6; i++)
            if(i != winner)
                order[at++] = w.d(i);
        return order;
    }

    @Test void twoTitlesArentADynasty(){
        TestWorld w = seasons(0, 0);
        assertTrue(Dynasties.titleRuns(w.world, w.formula).isEmpty());
    }

    @Test void threeTitlesAreForDriverAndTeam(){
        TestWorld w = seasons(0, 0, 0);
        List<Dynasties.TitleRun> runs = Dynasties.titleRuns(w.world, w.formula);
        Dynasties.TitleRun driver = runs.stream().filter(r -> !r.team()).findFirst().get();
        assertEquals(w.d(0), driver.holder());
        assertEquals(3, driver.length());
        assertTrue(driver.current());
        assertEquals(0, driver.endedIn());
        assertEquals(w.t(0), runs.stream().filter(Dynasties.TitleRun::team).findFirst().get().holder());
    }

    @Test void aRunEndsWhenSomeoneElseWins(){
        TestWorld w = seasons(0, 0, 0, 2);
        Dynasties.TitleRun driver = Dynasties.titleRuns(w.world, w.formula).stream().filter(r -> !r.team()).findFirst().get();
        assertEquals(YEAR, driver.from());
        assertEquals(YEAR + 2, driver.to());
        assertEquals(YEAR + 3, driver.endedIn());
        assertFalse(driver.current());
    }

    @Test void tenWinsInARowByATeam(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(12);
        for(int i = 0; i < 9; i++)
            w.runRound(order(w, i % 2));   // team 0's two drivers take turns
        assertTrue(Dynasties.winRuns(w.world, w.formula).isEmpty());
        w.runRound(order(w, 0));
        Dynasties.WinRun run = Dynasties.winRuns(w.world, w.formula).get(0);
        assertEquals(w.t(0), run.team());
        assertEquals(10, run.length());
        assertTrue(run.current());
        assertNull(run.endedBy());
        w.runRound(order(w, 4));
        run = Dynasties.winRuns(w.world, w.formula).get(0);
        assertEquals(11, run.endedBy().getRound());
        assertFalse(run.current());
    }

    @Test void classesAreScoredOnTheirBestFive(){
        TestWorld w = seasons(0, 0);
        RookieClasses field = new RookieClasses(w.world);
        assertEquals(List.of(YEAR), field.years());
        assertTrue(field.isStartingField(YEAR));
        assertNull(field.score(YEAR));
        assertNull(field.rank(YEAR));
        assertNull(field.sameAge(YEAR));
        double best = HallOfFame.points(w.world).values().stream().sorted(java.util.Comparator.reverseOrder()).limit(5).mapToDouble(p -> p).sum();
        assertEquals(best, field.score(YEAR, YEAR + 1), 0.051);
        assertTrue(field.score(YEAR, YEAR) < field.score(YEAR, YEAR + 1));
        assertEquals(w.d(0), field.best(YEAR).get(0).getId());
    }

    @Test void tipsFollowLastSeasonsResults(){
        TestWorld w = seasons(2, 2);   // driver 2 and team 1
        List<Contenders.Contender> tips = Contenders.tips(w.world, YEAR + 1, w.formula);
        assertEquals(List.of(w.d(2)), tips.get(0).drivers());
        assertEquals(w.t(1), tips.get(0).teamId());
        assertTrue(Contenders.tips(w.world, YEAR, w.formula).isEmpty());   // nothing to go on in the first season
        assertEquals(1, Contenders.form(w.world, YEAR, w.formula.getId()).get(w.d(2)).position());
    }
}
