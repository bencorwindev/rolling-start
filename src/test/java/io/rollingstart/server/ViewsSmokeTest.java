package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.Driver;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.PlannedTeam;
import io.rollingstart.Team;
import io.rollingstart.World;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.TeamGenerator.TeamDetails;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// Three seasons of a Quick Start career, then every read-only page for everything in it
public class ViewsSmokeTest {
    @TempDir Path dir;

    @Test void everyPageBuildsAfterSeveralSeasons() throws Exception {
        Game game = new Game(new SaveManager(dir));
        game.quickStart("Smoke");
        World world = game.requireWorld();
        for(int season = 0; season < 3; season++){
            game.finishSeason();
            game.finishAdditions();
            OffseasonRunner runner = game.runner();
            for(PlannedTeam planned : world.pendingNewTeams())
                runner.nameTeam(world, planned, TeamDetails.withNewOrganization("Newcomer " + world.teams().size(), Nationality.ITA, "Owner " + world.organizations().size()));
            if(world.newTeamsPlanned())
                game.advance();
            runner.confirmCalendars(world, OffseasonRunner.suggestedCalendars(world));
        }
        game.finishSeason();   // into the fourth offseason

        int stories = 0;
        for(int year : NewsViews.years(world)){
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) NewsViews.news(world, year).get("items");
            stories += items.size();
        }
        assertTrue(stories > 20, "stories " + stories);
        assertFalse(((List<?>) RecordViews.records(world, null).get("singles")).isEmpty());
        BrowseViews.hallOfFame(world);
        BrowseViews.history(world);
        for(Driver d : world.drivers())
            BrowseViews.driver(world, d.getId());
        for(Team t : world.teams())
            BrowseViews.team(world, t.getId());
        for(Organization o : world.organizations())
            BrowseViews.organization(world, o.getId());
        for(String filter : new String[]{"all", "racing", "reserve", "academy", "free", "retired"})
            BrowseViews.drivers(world, filter, "");
        assertEquals(4, BrowseViews.history(world).size());

        // Head-to-heads mirror each other: A's record against B is B's against A, reversed
        int pairs = 0;
        for(Driver d : world.drivers())
            for(Map<String, Object> h : RivalryViews.headToHeads(world, d.getId())){
                long mate = ((Number) ((Map<?, ?>) h.get("teammate")).get("id")).longValue();
                long team = ((Number) ((Map<?, ?>) h.get("team")).get("id")).longValue();
                Map<String, Object> mirror = RivalryViews.headToHeads(world, mate).stream()
                    .filter(m -> ((Number) ((Map<?, ?>) m.get("teammate")).get("id")).longValue() == d.getId()
                        && ((Number) ((Map<?, ?>) m.get("team")).get("id")).longValue() == team).findFirst().get();
                assertEquals(h.get("races"), mirror.get("races"));
                assertEquals(reversed((String) h.get("race")), mirror.get("race"));
                assertEquals(reversed((String) h.get("points")), mirror.get("points"));
                pairs++;
            }
        assertTrue(pairs > 50);
        assertFalse(RivalryViews.greatest(world).isEmpty());
        for(var series : world.allSeries()){
            Map<String, Object> chart = RivalryViews.pointsProgression(world, series.getId(), world.currentSeason().get().getYear());
            assertEquals(5, ((List<?>) chart.get("lines")).size());
        }
    }

    private static String reversed(String score){
        String[] parts = score.split("–");
        return parts[1] + "–" + parts[0];
    }
}
