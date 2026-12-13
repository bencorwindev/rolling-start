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
    private final java.util.List<Game> games = new java.util.ArrayList<>();

    // 1.3.1: autosaves are written in the background; each test's are finished before its folder goes
    private Game game(){
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        return game;
    }

    @org.junit.jupiter.api.AfterEach void finishSaves() throws Exception {
        for(Game game : games)
            game.saves().flush();
    }

    @Test void everyPageBuildsAfterSeveralSeasons() throws Exception {
        Game game = game();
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
        Map<String, Object> records = RecordViews.records(world, null);
        assertFalse(((List<?>) records.get("singles")).isEmpty());
        @SuppressWarnings("unchecked")
        List<String> boards = ((List<Map<String, Object>>) records.get("drivers")).stream().map(b -> (String) b.get("label")).toList();
        assertTrue(boards.containsAll(List.of("Hat-tricks", "Seasons raced", "Teams driven for", "Wins without a title", "Starts without a win", "Win percentage", "Most wins at one track")), boards.toString());
        @SuppressWarnings("unchecked")
        List<String> teamBoards = ((List<Map<String, Object>>) records.get("teams")).stream().map(b -> (String) b.get("label")).toList();
        assertTrue(teamBoards.containsAll(List.of("Podiums", "One-two finishes", "Drivers' titles")), teamBoards.toString());
        @SuppressWarnings("unchecked")
        List<String> singles = ((List<Map<String, Object>>) records.get("singles")).stream().map(r -> (String) r.get("label")).toList();
        assertTrue(singles.containsAll(List.of("Youngest champion", "Oldest champion", "Biggest title margin", "Closest title", "Most podiums in a season",
            "Most poles in a season", "Youngest pole sitter", "Closest finish", "Biggest winning margin")), singles.toString());
        for(io.rollingstart.Series series : world.allSeries())
            RecordViews.records(world, series.getId());
        BrowseViews.hallOfFame(world);
        BrowseViews.history(world);
        DynastyViews.dynasties(world);
        for(io.rollingstart.Season season : world.seasons())
            for(long seriesId : season.getCalendars().keySet()){
                if(season.getYear() == world.getFirstYear())
                    continue;
                Map<String, Object> preview = PreviewViews.preview(world, season.getYear(), seriesId);
                assertEquals(season.getYear(), preview.get("year"));
                assertEquals(seriesId, preview.get("picked"));
                assertTrue(((List<?>) preview.get("contenders")).size() <= 3);
                assertFalse(preview.toString().toLowerCase().contains("rating"));
            }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> classes = (List<Map<String, Object>>) RookieViews.classes(world).get("classes");
        assertEquals(world.drivers().size(), classes.stream().mapToInt(c -> (int) c.get("drivers")).sum());   // everyone is in one class
        assertEquals(true, classes.get(classes.size() - 1).get("startingField"));
        for(Map<String, Object> c : classes){
            Map<String, Object> page = RookieViews.rookieClass(world, (int) c.get("year"));
            assertEquals(c.get("score"), page.get("score"));
            assertEquals(c.get("drivers"), ((List<?>) page.get("roster")).size());
        }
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

    // "Name (Country) retires after N wins and M podiums, last with Team in the Series"
    @Test void retirementHeadlinesTellTheCareer() throws Exception {
        Game game = game();
        game.quickStart("Retirements");
        World world = game.requireWorld();
        game.finishSeason();
        game.finishAdditions();
        Driver retired = world.drivers().stream()   // a retiree who raced, else anyone who raced (the headline reads the same)
            .filter(d -> world.careerStats(d.getId()).starts() > 0)
            .min(java.util.Comparator.comparing((Driver d) -> d.getStatus() != io.rollingstart.DriverStatus.RETIRED)).orElseThrow();
        var stats = world.careerStats(retired.getId());
        String headline = NewsViews.retirementHeadline(world, retired, stats);
        assertTrue(headline.startsWith(retired.getName() + " (" + retired.getNationality().getDisplayName() + ") retires "), headline);
        assertTrue(headline.contains(stats.podiums() + (stats.podiums() == 1 ? " podium" : " podiums") + ", last with "), headline);
        assertTrue(headline.matches(".+, last with .+ in the .+"), headline);
        io.rollingstart.CareerStats champion = new io.rollingstart.CareerStats(50, 9, 20, 4, 3, 900, 2);
        assertTrue(NewsViews.retirementHeadline(world, retired, champion).contains(" retires with 2 titles, 9 wins and 20 podiums, last with "));
    }

    // A Quick Start career whose top series switches to stages and NASCAR-style playoffs:
    // two seasons play through, and the tables, marks and news follow the playoffs
    @Test void playoffsAndStagesThroughWholeSeasons() throws Exception {
        Game game = game();
        game.quickStart("Playoffs");
        World world = game.requireWorld();
        io.rollingstart.Series premier = world.allSeries().iterator().next();
        game.finishSeason();
        world.changeStages(premier.getId(), 3);
        world.changePlayoffs(premier.getId(), io.rollingstart.PlayoffFormat.preset());
        for(int season = 0; season < 2; season++){
            if(season > 0)
                game.finishSeason();
            game.finishAdditions();
            OffseasonRunner runner = game.runner();
            for(PlannedTeam planned : world.pendingNewTeams())
                runner.nameTeam(world, planned, TeamDetails.withNewOrganization("Newcomer " + world.teams().size(), Nationality.ITA, "Owner " + world.organizations().size()));
            if(world.newTeamsPlanned())
                game.advance();
            if(season == 0){   // scoring changes with the calendars, once the grids are known
                var old = world.scoringSystem(premier.getScoringSystemId());
                var stock = world.addScoringSystem("Stock", old.getRacePoints(), old.getPoleBonus(), old.getFastestLapBonus(), old.getFastestLapCutoff(), List.of(10, 9, 8, 7, 6, 5, 4, 3, 2, 1));
                world.changeScoringSystem(premier.getId(), stock.getId());
            }
            runner.confirmCalendars(world, OffseasonRunner.suggestedCalendars(world));
        }
        game.finishSeason();
        int year = world.currentSeason().get().getYear();
        var table = world.season(year).finalStandings(premier.getId()).get();
        assertTrue(table.playoffs());
        Map<String, Object> view = BrowseViews.finalTable(world, premier.getId(), year);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) view.get("drivers");
        assertEquals("CHAMPION", rows.get(0).get("playoff"));
        assertEquals(16, rows.stream().filter(r -> r.containsKey("playoff")).count());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) NewsViews.news(world, year).get("items");
        List<String> headlines = items.stream().map(i -> (String) i.get("headline")).toList();
        assertTrue(headlines.stream().anyMatch(h -> h.endsWith("regular-season champion")), headlines.toString());
        assertTrue(headlines.stream().anyMatch(h -> h.equals("16 drivers make the " + premier.getName() + " playoffs")));
        assertEquals(3, headlines.stream().filter(h -> h.endsWith("out of the " + premier.getName() + " playoffs")).count());
        assertTrue(headlines.stream().anyMatch(h -> h.endsWith("will race for the " + premier.getName() + " title")));
        assertTrue(headlines.stream().noneMatch(h -> h.contains("clinches the " + premier.getName())));
        assertTrue(world.careerStats(table.driverChampion()).championships() >= 1);
    }
}
