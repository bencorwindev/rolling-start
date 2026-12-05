package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.SeasonRunner;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.2: weekends. Formula races on weekends 1 and 4, Junior on weekends 2 and 3: nobody
// races the same weekend, and the season ends after weekend 4.
public class WeekendsTest {
    private static TestWorld staggered(){
        TestWorld w = new TestWorld();
        Series junior = w.addJunior();
        w.signFullGrid();
        w.signJuniorGrid();
        w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId(), w.oval.getId()), junior.getId(), List.of(w.road.getId(), w.road.getId())),
            Map.of(), Map.of(w.formula.getId(), List.of(1, 4), junior.getId(), List.of(2, 3)));
        w.numberCars();
        w.world.startSeason();
        return w;
    }
    private static long junior(TestWorld w){
        return w.world.team(w.t(3)).getSeriesId();
    }

    @Nested class TheCalendar {
        @Test void eachSeriesRacesOnItsOwnWeekends(){
            TestWorld w = staggered();
            Season season = w.world.currentSeason().get();
            assertEquals(4, season.roundCount());
            assertEquals(List.of(1, 4), season.weekendsFor(w.formula.getId()));
            assertEquals(OptionalLong.of(w.road.getId()), season.trackFor(w.formula.getId(), 1));
            assertTrue(season.trackFor(w.formula.getId(), 2).isEmpty());
            assertEquals(OptionalLong.of(w.oval.getId()), season.trackFor(w.formula.getId(), 4));
        }
        @Test void weeksMustBeInOrderAndFitTheSeason(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId(), w.road.getId())),
                Map.of(), Map.of(w.formula.getId(), List.of(3, 2))));
            assertEquals("Series 0's races must be in week order", e.getMessage());
            Exception late = assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId())),
                Map.of(), Map.of(w.formula.getId(), List.of(53))));
            assertEquals("Weeks run from 1 to 52", late.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId())),
                Map.of(), Map.of(w.formula.getId(), List.of(1, 2))));
            List<Long> five = java.util.Collections.nCopies(5, w.road.getId());
            Exception crowded = assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(w.formula.getId(), five),
                Map.of(), Map.of(w.formula.getId(), List.of(4, 4, 4, 4, 4))));
            assertEquals("Series 0 has more than 4 races in week 4", crowded.getMessage());
        }
        @Test void withoutWeekendsSeriesRaceOnTheFirstOnes(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(3);
            assertEquals(List.of(1, 2, 3), w.world.currentSeason().get().weekendsFor(w.formula.getId()));
        }
        @Test void aRaceLengthBelongsToARaceWeekend(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId())),
                Map.of(w.formula.getId(), Map.of(2, RaceLength.laps(10))), Map.of(w.formula.getId(), List.of(5))));
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId())), Map.of(w.formula.getId(), Map.of(5, RaceLength.laps(10))), Map.of(w.formula.getId(), List.of(5)));
            assertEquals(Map.of(5, RaceLength.laps(10)), w.world.upcomingRaceLengths().get(w.formula.getId()));
        }
    }

    @Nested class Racing {
        @Test void weekendsRunInOrderWithOnlyTheirSeries(){
            TestWorld w = staggered();
            SeasonRunner runner = new SeasonRunner(new RandomDiceRoller(new Random(1)));
            runner.runRound(w.world);
            assertEquals(1, w.world.resultsFor(YEAR, w.formula.getId()).size());
            assertEquals(0, w.world.resultsFor(YEAR, junior(w)).size());
            runner.runRound(w.world);
            runner.runRound(w.world);
            assertEquals(2, w.world.resultsFor(YEAR, junior(w)).size());
            assertEquals(3, w.world.completedRounds());
            runner.runRound(w.world);
            assertEquals(2, w.world.resultsFor(YEAR, w.formula.getId()).get(1).getRound() == 4 ? 2 : 0);
            assertEquals(4, w.world.completedRounds());
            w.world.closeSeason(new RandomDiceRoller(new Random(2)));
        }
        // Weekends nobody races are skipped: Formula on 1 and 10, so after weekend 1 the next is 10
        @Test void emptyWeekendsAreSkipped(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId(), w.road.getId())), Map.of(), Map.of(w.formula.getId(), List.of(1, 10)));
            w.numberCars();
            w.world.startSeason();
            w.runRound();
            assertEquals(9, w.world.completedRounds());
            w.runRound();
            assertEquals(10, w.world.completedRounds());
            assertEquals(10, w.world.resultsFor(YEAR, w.formula.getId()).get(1).getRound());
        }
        // A driver can't be injured on a weekend their series doesn't race
        @Test void injuriesFollowTheWeekends(){
            TestWorld w = staggered();
            w.runRound();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 2, AbsenceReason.INJURY));
            assertTrue(e.getMessage().contains("doesn't race in round 2"), e.getMessage());
        }
    }

    @Nested class History {
        @Test void weekendsSurviveASaveAndAreSuggestedNextYear(){
            TestWorld w = staggered();
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(List.of(1, 4), loaded.currentSeason().get().weekendsFor(w.formula.getId()));
            new SeasonRunner(new RandomDiceRoller(new Random(3))).finishSeason(w.world);
            assertEquals(List.of(2, 3), io.rollingstart.engine.OffseasonRunner.suggestedWeekends(w.world).get(junior(w)));
        }
        @Test void classesRaceOnTheirHostsWeekends(){
            TestWorld w = new TestWorld();
            Series gt = w.world.addClass(w.formula.getId(), "Proto", "GT", 1, 3, 4, 0.1);
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId())), Map.of(), Map.of(w.formula.getId(), List.of(7)));
            assertEquals(List.of(7), w.world.upcomingWeekends().get(gt.getId()));
            assertEquals(Optional.of(List.of(7)), Optional.ofNullable(w.world.upcomingWeekends().get(gt.getId())));
        }
    }
}
