package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.rollingstart.engine.SeasonRunner;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.3: in a spec series every team races the same car. The team part of a car's rating is the
// common car (the team center, 1.5) plus the series' share of the team's distance from it, with
// no track specialties. Teams 0-2 are rated 1.5, 1.4 and 1.3.
public class SpecSeriesTest {
    private static TestWorld spec(double share){
        TestWorld w = new TestWorld();
        w.world.changeSpec(w.formula.getId(), share);
        w.signFullGrid();
        w.start(2);
        return w;
    }

    @Nested class Cars {
        @Test void theCommonCarPlusTheTeamsShare(){
            TeamRatingSnapshot strong = new TeamRatingSnapshot(2.3, new TrackAdjustments(0.2, 0.1));
            assertEquals(1.7, strong.inSpecSeries(0.25, 1.5).rating());
            assertEquals(1.35, new TeamRatingSnapshot(0.9, TestWorld.NEUTRAL).inSpecSeries(0.25, 1.5).rating());
            assertEquals(1.5, strong.inSpecSeries(0, 1.5).rating());
            assertEquals(0.0, strong.inSpecSeries(0.25, 1.5).trackAdjustments().getAdjustment(TrackType.OVAL));   // no specialties
            assertEquals(0.0, strong.inSpecSeries(0.25, 1.5).trackAdjustments().getAdjustment(TrackType.ROAD));
        }
        @Test void raceEntriesUseTheSpecCar(){
            TestWorld w = spec(0.25);
            Season season = w.world.currentSeason().get();
            assertEquals(1.48, w.world.carRating(season, w.t(1), w.formula.getId()).rating());   // 1.5 + 0.25 × -0.1, to the hundredth
            assertEquals(1.45, w.world.carRating(season, w.t(2), w.formula.getId()).rating());
            assertEquals(1.4, season.startingTeamRating(w.t(1)).get().rating());   // the team's own rating is kept
            w.runRound();
            for(RaceEntry entry : w.world.resultsFor(YEAR, w.formula.getId()).get(0).getEntries())
                assertEquals(w.world.carRating(season, entry.teamId(), w.formula.getId()).rating(), entry.teamRating());
        }
        @Test void ordinarySeriesAreUnchanged(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(2);
            Season season = w.world.currentSeason().get();
            assertEquals(Optional.empty(), season.specShareFor(w.formula.getId()));
            assertEquals(season.startingTeamRating(w.t(2)).get(), w.world.carRating(season, w.t(2), w.formula.getId()));
        }
        @Test void aSeasonRunsToTheEnd(){
            TestWorld w = spec(0);
            new SeasonRunner(new RandomDiceRoller(new Random(5))).finishSeason(w.world);
            assertEquals(2, w.world.resultsFor(YEAR, w.formula.getId()).size());
        }
        @Test void guestsDriveTheSpecCar(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            w.world.changeSpec(w.formula.getId(), 0.0);
            w.signFullGrid();
            w.signJuniorGrid();
            w.start(2);
            Season season = w.world.currentSeason().get();
            long juniorTeam = w.world.activeTeamsIn(junior.getId()).get(0).getId();
            assertEquals(1.5, w.world.carRating(season, juniorTeam, w.formula.getId()).rating());   // a guest in Formula
            assertEquals(season.startingTeamRating(juniorTeam).get(), w.world.carRating(season, juniorTeam, junior.getId()));   // at home
        }
    }

    @Nested class Expectations {
        // Drivers rated so that, with the cars counting, team 0's are expected first; in a spec
        // series with no team difference, team 2's better drivers are
        private static TestWorld close(Double share){
            TestWorld w = new TestWorld(Rules.defaults(), 1.0, 1.0, 1.05, 1.05, 1.1, 1.1);
            w.world.changeSpec(w.formula.getId(), share);
            w.signFullGrid();
            w.start(2);
            return w;
        }
        @Test void driversAreJudgedOnTheirOwnInASpecSeries(){
            assertEquals(1, close(null).world.expectedPositions(YEAR, close(null).formula.getId()).get(close(null).d(0)));
            TestWorld spec = close(0.0);
            Map<Long, Integer> expected = spec.world.expectedPositions(YEAR, spec.formula.getId());
            assertEquals(1, expected.get(spec.d(4)));
            assertEquals(5, expected.get(spec.d(0)));
        }
    }

    @Nested class Limits {
        @Test void fromZeroToAllOfIt(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.changeSpec(w.formula.getId(), 1.2));
            assertEquals("A spec series' team share must be from 0% to 100%", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.changeSpec(w.formula.getId(), -0.1));
            w.world.changeSpec(w.formula.getId(), 1.0);
            assertEquals(1.0, w.formula.getSpecShare().get());
            w.world.changeSpec(w.formula.getId(), null);
            assertFalse(w.formula.isSpec());
        }
        @Test void notMidSeasonAndFromTheNextSeason(){
            TestWorld w = spec(0.25);
            assertThrows(IllegalStateException.class, () -> w.world.changeSpec(w.formula.getId(), null));
            new SeasonRunner(new RandomDiceRoller(new Random(5))).finishSeason(w.world);
            w.toStep(4);
            w.world.changeSpec(w.formula.getId(), null);
            assertEquals(0.25, w.world.currentSeason().get().specShareFor(w.formula.getId()).get());   // the season played keeps its setting
            assertFalse(w.formula.isSpec());
        }
        @Test void eachClassSetsItsOwn(){
            TestWorld w = new TestWorld();
            Series gt = w.world.addClass(w.formula.getId(), "Proto", "GT", 1, 3, 4, 0.10);
            w.world.changeSpec(gt.getId(), 0.1);
            assertTrue(gt.isSpec());
            assertFalse(w.formula.isSpec());
        }
    }

    // 2.1
    @Nested class Locked {
        @Test void onlyASpecSeriesUntilItIsOrdinaryAgain(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalArgumentException.class, () -> w.world.changeSpecLock(w.formula.getId(), true));
            w.world.changeSpec(w.formula.getId(), 0.3);
            w.world.changeSpecLock(w.formula.getId(), true);
            w.world.changeSpec(w.formula.getId(), 0.2);   // the team share can still change
            assertTrue(w.formula.isSpecLocked());
            w.world.changeSpec(w.formula.getId(), null);
            assertFalse(w.formula.isSpecLocked());
        }
        @Test void savedAndOffInEarlierSaves(){
            TestWorld w = new TestWorld();
            w.world.changeSpec(w.formula.getId(), 0.3);
            assertFalse(new Gson().toJson(w.world.toSave()).contains("specLocked"));
            w.world.changeSpecLock(w.formula.getId(), true);
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertTrue(loaded.series(w.formula.getId()).isSpecLocked());
        }
        @Test void notMidSeason(){
            TestWorld w = spec(0.25);
            assertThrows(IllegalStateException.class, () -> w.world.changeSpecLock(w.formula.getId(), true));
        }
    }

    @Nested class Saves {
        @Test void theSeriesAndEachSeasonKeepTheirSetting(){
            TestWorld w = spec(0.25);
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(0.25, loaded.series(w.formula.getId()).getSpecShare().get());
            assertEquals(0.25, loaded.currentSeason().get().specShareFor(w.formula.getId()).get());
        }
        @Test void earlierSavesHaveNoSpecSeries(){
            TestWorld w = spec(0.25);
            JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
            for(JsonElement s : root.getAsJsonArray("series"))
                s.getAsJsonObject().remove("specShare");
            for(JsonElement season : root.getAsJsonArray("seasons"))
                for(JsonElement c : season.getAsJsonObject().getAsJsonArray("calendars"))
                    c.getAsJsonObject().remove("specShare");
            World loaded = World.restore(new Gson().fromJson(root, WorldSave.class));
            assertFalse(loaded.series(w.formula.getId()).isSpec());
            assertEquals(Map.of(), loaded.currentSeason().get().getSpecShares());
            assertEquals(List.of(), List.copyOf(loaded.currentSeason().get().getSpecShares().keySet()));
        }
    }
}
