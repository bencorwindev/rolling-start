package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.1: playoffs. A scripted five-race season: three regular-season races, a one-race
// round sending two of four through, and a one-race final (best finisher wins).
//
// Points 10-6-4-3-2-1. After the regular season: driver 1 26 (2 wins), driver 2 16,
// driver 5 12 (1 win), driver 3 11, driver 4 7, driver 0 6. Winners go in first: 1 and 5,
// then 2 and 3 on points. Banks (5 a win, seed bonus 3-2-1): 1 13, 5 6, 2 2, 3 0.
// Round 1: driver 3 wins and is through; 1 has 13 + 2 = 15, 5 has 6 + 1, 2 has 2 + 4, so
// 1 joins 3 in the final and 5 then 2 go out. Final: driver 1 finishes ahead of 3.
public class PlayoffsTest {
    static final PlayoffFormat FORMAT = new PlayoffFormat(4, List.of(new PlayoffFormat.Round(1, 2)), 1, PlayoffFormat.FinalRule.BEST_FINISHER,
        5, 1, List.of(3, 2, 1));

    private static TestWorld season(PlayoffFormat format){
        TestWorld w = new TestWorld();
        w.world.changePlayoffs(w.formula.getId(), format);
        w.signFullGrid();
        w.start(5);
        return w;
    }
    private static void regularSeason(TestWorld w){
        w.runRound(5, 1, 2, 3, 4, 0);
        w.runRound(1, 2, 3, 4, 0, 5);
        w.runRound(1, 2, 3, 0, 4, 5);
    }
    private static Playoffs.State state(TestWorld w){
        return w.world.playoffState(YEAR, w.formula.getId()).get();
    }
    private static List<Long> ids(TestWorld w, int... drivers){
        return java.util.Arrays.stream(drivers).mapToObj(w::d).toList();
    }

    @Nested class TheFormat {
        @Test void presetIsNascarStyle(){
            PlayoffFormat preset = PlayoffFormat.preset();
            assertEquals(16, preset.qualifiers());
            assertEquals(10, preset.totalRaces());
            assertEquals(4, preset.finalists());
            assertEquals(15, preset.seedBonusFor(1));
            assertEquals(0, preset.seedBonusFor(11));
        }
        @Test void everyRoundMustCutTheField(){
            Exception e = assertThrows(IllegalArgumentException.class, () -> new PlayoffFormat(8, List.of(new PlayoffFormat.Round(2, 8)), 1,
                PlayoffFormat.FinalRule.BEST_FINISHER, 5, 1, List.of()));
            assertEquals("Each round must cut the field: 8 drivers can't send 8 through", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> new PlayoffFormat(8, List.of(), 1, PlayoffFormat.FinalRule.BEST_FINISHER, 5, 1, List.of(1, 2)));
        }
        @Test void theCalendarMustLeaveARegularSeason(){
            TestWorld w = new TestWorld();
            w.world.changePlayoffs(w.formula.getId(), FORMAT);   // two playoff races
            w.signFullGrid();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.start(2));
            assertTrue(e.getMessage().contains("needs at least 3 to leave a regular season"), e.getMessage());
        }
        @Test void onlyInSetupOrStepFour(){
            TestWorld w = season(FORMAT);
            assertThrows(IllegalStateException.class, () -> w.world.changePlayoffs(w.formula.getId(), null));
        }
    }

    @Nested class ThroughTheSeason {
        @Test void beforeTheEndOfTheRegularSeasonItsAPointsTable(){
            TestWorld w = season(FORMAT);
            w.runRound(5, 1, 2, 3, 4, 0);
            assertFalse(state(w).started());
            assertEquals(w.d(5), w.world.liveDriverStandings(w.formula.getId()).get(0).id());
        }
        @Test void theFieldIsSetWithWinnersFirst(){
            TestWorld w = season(FORMAT);
            regularSeason(w);
            Playoffs.State s = state(w);
            assertTrue(s.started());
            assertEquals(Optional.of(w.d(1)), s.regularSeasonChampion());
            assertEquals(ids(w, 1, 5, 2, 3), s.qualifiers());
            assertEquals(ids(w, 1, 5, 2, 3), s.order());   // by banked playoff points: 13, 6, 2, 0
            assertEquals(Map.of(w.d(1), 13, w.d(5), 6, w.d(2), 2, w.d(3), 0), s.playoffPoints());
            assertEquals(1, s.currentRound());
            assertEquals(2, s.advancing());
            // The live table puts the playoff drivers first, whatever their season points
            assertEquals(ids(w, 1, 5, 2, 3, 4, 0), w.world.liveDriverStandings(w.formula.getId()).stream().map(RankedStanding::id).toList());
        }
        @Test void aRoundWinnerGoesThroughAndTheRestGoOnPoints(){
            TestWorld w = season(FORMAT);
            regularSeason(w);
            w.runRound(3, 0, 2, 4, 1, 5);
            Playoffs.State s = state(w);
            assertEquals(2, s.currentRound());   // the final
            assertEquals(ids(w, 1, 3, 5, 2), s.order());   // the finalists start level; the regular season breaks the tie
            assertEquals(Map.of(w.d(5), 1, w.d(2), 1), s.eliminatedInRound());
            assertEquals(Playoffs.Status.FINALIST, s.status().get(w.d(3)));
            assertEquals(Playoffs.Status.ELIMINATED, s.status().get(w.d(5)));
        }
        @Test void theBestFinisherInTheFinalIsChampion(){
            TestWorld w = season(FORMAT);
            regularSeason(w);
            w.runRound(3, 0, 2, 4, 1, 5);
            w.runRound(4, 0, 1, 3, 2, 5);
            Playoffs.State s = state(w);
            assertTrue(s.complete());
            assertEquals(Optional.of(w.d(1)), s.champion());
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            SeriesStandings table = w.world.season(YEAR).finalStandings(w.formula.getId()).get();
            assertTrue(table.playoffs());
            assertEquals(ids(w, 1, 3, 5, 2, 4, 0), table.drivers().stream().map(Standing::id).toList());   // then 4 (20 pts) and 0 (18)
            assertEquals(w.d(1), table.driverChampion());
            assertEquals(1, w.world.careerStats(w.d(1)).championships());
            // The teams' championship stays on points
            int best = table.teams().stream().mapToInt(Standing::points).max().getAsInt();
            assertEquals(best, table.teams().get(0).points());
        }
        @Test void mostPointsInTheFinalStartsEveryoneLevel(){
            PlayoffFormat points = new PlayoffFormat(4, List.of(new PlayoffFormat.Round(1, 2)), 1, PlayoffFormat.FinalRule.MOST_POINTS, 5, 1, List.of(3, 2, 1));
            TestWorld w = season(points);
            regularSeason(w);
            w.runRound(3, 0, 2, 4, 1, 5);
            w.runRound(3, 0, 1, 4, 2, 5);   // 3 scores 10 in the final, 1 scores 4
            assertEquals(Optional.of(w.d(3)), state(w).champion());
        }
    }

    // Underperformance and progression judge the regular season
    @Nested class RegularSeasonOnly {
        @Test void positionsComeFromTheRegularSeason(){
            TestWorld w = season(FORMAT);
            regularSeason(w);
            w.runRound(3, 0, 2, 4, 1, 5);
            w.runRound(4, 0, 1, 3, 2, 5);
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            Map<Long, Integer> regular = w.world.regularSeasonPositions(YEAR, w.formula.getId());
            assertEquals(1, regular.get(w.d(1)));
            assertEquals(3, regular.get(w.d(5)));
            assertEquals(5, w.world.resultPosition(w.d(4), YEAR, w.formula.getId()));   // 5th in the regular season, 5th in the table too
            assertEquals(4, w.world.resultPosition(w.d(3), YEAR, w.formula.getId()));   // runner-up in the playoffs, 4th in the regular season
        }
    }

    @Nested class History {
        @Test void theSeasonKeepsTheFormatItStartedWith(){
            TestWorld w = season(FORMAT);
            regularSeason(w);
            w.runRound(3, 0, 2, 4, 1, 5);
            w.runRound(4, 0, 1, 3, 2, 5);
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(4);
            w.world.changePlayoffs(w.formula.getId(), null);
            assertEquals(Optional.of(FORMAT), w.world.season(YEAR).playoffsFor(w.formula.getId()));
            assertEquals(Optional.of(w.d(1)), state(w).champion());
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(Optional.of(FORMAT), loaded.season(YEAR).playoffsFor(w.formula.getId()));
            assertTrue(loaded.season(YEAR).finalStandings(w.formula.getId()).get().playoffs());
            assertEquals(Optional.empty(), loaded.series(w.formula.getId()).getPlayoffs());
        }
        @Test void theSeriesSettingSurvivesASave(){
            TestWorld w = new TestWorld();
            w.world.changePlayoffs(w.formula.getId(), PlayoffFormat.preset());
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(Optional.of(PlayoffFormat.preset()), loaded.series(w.formula.getId()).getPlayoffs());
        }
    }
}
