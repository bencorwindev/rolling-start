package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.QuickStart;
import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.StartingField;
import io.rollingstart.engine.TeamGenerator;
import java.util.Random;
import org.junit.jupiter.api.Test;

// 2.1: a series only women may race in
public class WomenOnlyTest {
    private static World structure(boolean top, boolean lower){
        World world = new World(Rules.defaults(), YEAR);
        Pyramid pyramid = world.addPyramid("World", 1.0);
        ScoringSystem simple = world.addScoringSystem("Simple", java.util.List.of(10, 6, 4, 3, 2, 1), 0, 0, 0);
        Series formula = world.addSeries("Formula", pyramid.getID(), 1, 2, 3, 5, simple.getId(), RaceLength.laps(10));
        Series junior = world.addSeries("Junior", pyramid.getID(), 2, 2, 3, 5, simple.getId(), RaceLength.laps(10));
        world.changeWomenOnly(formula.getId(), top);
        world.changeWomenOnly(junior.getId(), lower);
        world.addTrack("Lakeside", Nationality.CAN, TrackType.ROAD, 5000);
        for(int i = 0; i < 3; i++){
            Organization org = world.addOrganization("Org " + i, ManagementStyle.NEUTRAL, 10_000_000);
            world.addStartingTeam("Team " + i, formula.getId(), org.getId(), Nationality.GBR, 1.5 - i * 0.1, TestWorld.NEUTRAL);
            world.addStartingTeam("Junior " + i, junior.getId(), org.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
        }
        return world;
    }
    private static void fill(World world, int seed){
        new StartingField(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES).generateAndSign(world);
    }

    // Full grids, and no man with any contract for the season in a women-only series
    private static void check(World world){
        int year = world.currentSeason().map(Season::getYear).orElse(YEAR);
        for(Team team : world.teams())
            if(team.getStatus() == TeamStatus.ACTIVE)
                assertEquals(world.series(team.getSeriesId()).seatsPerTeam(), world.raceDriversOf(team.getId(), year, 1).size(), team.getName());
        for(SeatContract c : world.seatContracts())
            if(c.isActiveIn(year, 1))
                assertTrue(world.openToGender(c.getDriverId(), world.team(c.getTeamId()).getSeriesId()), c.toString());
    }

    // Plays a season out and the offseason after it; turns the setting on or off during the additions
    private static void season(World world, SeasonRunner seasons, OffseasonRunner runner, TeamGenerator teams, Long change, boolean on){
        seasons.finishSeason(world);
        OffseasonRunner.Pause pause = runner.advance(world);
        for(int guard = 0; pause != OffseasonRunner.Pause.SEASON_STARTED; guard++){
            assertTrue(guard < 60);
            if(pause == OffseasonRunner.Pause.ADDITIONS && change != null)
                world.changeWomenOnly(change, on);
            pause = switch(pause){
                case ADDITIONS -> runner.finishAdditions(world);
                case NEW_TEAMS -> {
                    for(PlannedTeam planned : world.pendingNewTeams())
                        runner.nameTeam(world, planned, teams.randomDetails(world, TestWorld.NAMES));
                    yield runner.advance(world);
                }
                case CALENDARS -> runner.confirmCalendars(world, OffseasonRunner.suggestedCalendars(world));
                default -> runner.advance(world);
            };
        }
    }

    private static void sign(World world, Driver driver, long team, ContractType type){
        world.addSeatContract(driver.getId(), team, type, YEAR, java.util.List.of(world.minimumSalary(team)), false, false, java.util.Optional.empty());
    }

    @Test void menCannotSign(){
        World world = structure(true, false);
        long team = world.teams().stream().toList().get(0).getId(), junior = world.teams().stream().toList().get(1).getId();
        Driver man = world.addDriver("Max Man", YEAR - 25, Nationality.GBR, Gender.MALE, 1.5, TestWorld.NEUTRAL, false);
        Driver woman = world.addDriver("Wendy Woman", YEAR - 25, Nationality.GBR, Gender.FEMALE, 1.5, TestWorld.NEUTRAL, false);
        for(ContractType type : new ContractType[]{ ContractType.RACE, ContractType.RESERVE }){
            Exception e = assertThrows(IllegalArgumentException.class, () -> sign(world, man, team, type));
            assertEquals("Only women can race in Formula", e.getMessage());
        }
        sign(world, woman, team, ContractType.RACE);
        sign(world, man, junior, ContractType.RACE);
        assertFalse(world.mayRaceIn(man.getId(), world.team(team).getSeriesId()));
        // too late in setup for a series with a man in it
        assertThrows(IllegalStateException.class, () -> world.changeWomenOnly(world.team(junior).getSeriesId(), true));
    }

    @Test void startingFieldsFill(){
        for(int seed = 0; seed < 10; seed++)
            for(int kind = 1; kind < 4; kind++){
                World world = structure((kind & 1) != 0, (kind & 2) != 0);
                fill(world, seed);
                check(world);
            }
    }

    @Test void theSettingIsSaved(){
        World world = structure(true, false);
        fill(world, 1);
        World loaded = World.restore(new com.google.gson.Gson().fromJson(new com.google.gson.Gson().toJson(world.toSave()), WorldSave.class));
        assertTrue(loaded.allSeries().stream().toList().get(0).isWomenOnly());
        assertFalse(loaded.allSeries().stream().toList().get(1).isWomenOnly());
    }

    @Test void turnedOnAndOffInAnOffseason(){
        for(int seed = 0; seed < 4; seed++)
            for(int which = 0; which < 3; which++){
                RandomDiceRoller dice = new RandomDiceRoller(new Random(seed));
                World world = QuickStart.create(Rules.defaults(), YEAR, dice, TestWorld.NAMES);
                SeasonRunner seasons = new SeasonRunner(dice);
                OffseasonRunner runner = new OffseasonRunner(dice, TestWorld.NAMES);
                TeamGenerator teams = new TeamGenerator(dice);
                long series = world.allSeries().stream().toList().get(which).getId();
                assertThrows(IllegalStateException.class, () -> world.changeWomenOnly(series, true));   // not during a season
                season(world, seasons, runner, teams, series, true);
                check(world);
                int year = world.currentSeason().get().getYear();
                assertTrue(world.seatContracts().stream().anyMatch(c -> c.getEndReason().filter(r -> r == ContractEndReason.WOMEN_ONLY).isPresent()));
                for(int i = 0; i < 5; i++){
                    season(world, seasons, runner, teams, null, false);
                    check(world);
                }
                // nobody raced there who shouldn't have: not as a stand-in or a guest either
                for(int y = year; y < world.currentSeason().get().getYear(); y++)
                    for(RaceResult result : world.resultsFor(y, series))
                        for(RaceEntry entry : result.getEntries())
                            assertEquals(Gender.FEMALE, world.driver(entry.driverId()).getGender());
                season(world, seasons, runner, teams, series, false);
                assertFalse(world.series(series).isWomenOnly());
                check(world);
            }
    }
}
