package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.1: editing the universe in setup and at offseason step 4. Renames keep the name used
// at the time; scoring systems never change but series switch between them; team limits,
// cars per team and race lengths apply from the coming season.
public class UniverseEditingTest {
    // Season YEAR played (one round), now in the offseason at step 1
    private static TestWorld offseason(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(1);
        w.runRound();
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        return w;
    }

    @Nested class Renames {
        @Test void inSetupTheNameIsSimplyReplaced(){
            TestWorld w = new TestWorld();
            w.world.renameTeam(w.t(0), "Works Team");
            assertEquals("Works Team", w.world.team(w.t(0)).getName());
            assertEquals("Works Team", w.world.team(w.t(0)).getName(YEAR));
            assertTrue(w.world.team(w.t(0)).getEarlierNames().isEmpty());
        }
        @Test void betweenSeasonsHistoryKeepsTheNameAtTheTime(){
            TestWorld w = offseason();
            w.toStep(4);
            w.world.renameSeries(w.formula.getId(), "Grand Prix");
            w.world.renameTeam(w.t(0), "Works Team");
            w.world.renameOrganization(w.o(1), "Holdings");
            w.world.renamePyramid(w.pyramid.getID(), "Open Wheel");
            Series series = w.world.series(w.formula.getId());
            assertEquals("Grand Prix", series.getName());
            assertEquals("Formula", series.getName(YEAR));
            assertEquals("Grand Prix", series.getName(YEAR + 1));
            assertEquals(List.of(new EarlierName("Formula", YEAR)), series.getEarlierNames());
            assertEquals("Team 0", w.world.team(w.t(0)).getName(YEAR));
            assertEquals("Org 1", w.world.organization(w.o(1)).getName(YEAR));
            assertEquals("World", w.world.pyramid(w.pyramid.getID()).getName(YEAR));
        }
        @Test void renamingTwiceInOneOffseasonKeepsOnlyTheLastSeasonsName(){
            TestWorld w = offseason();
            w.toStep(4);
            w.world.renameTeam(w.t(0), "First Try");
            w.world.renameTeam(w.t(0), "Second Try");
            assertEquals(List.of(new EarlierName("Team 0", YEAR)), w.world.team(w.t(0)).getEarlierNames());
            w.world.renameTeam(w.t(0), "Team 0");   // back to how it was: nothing changed after all
            assertTrue(w.world.team(w.t(0)).getEarlierNames().isEmpty());
        }
        @Test void onlyInSetupOrStepFour(){
            TestWorld w = offseason();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.renameTeam(w.t(0), "Early"));
            assertEquals("Renaming a team happens in offseason step 4; the offseason is at step 1", e.getMessage());
            w.toStep(5);
            assertThrows(IllegalStateException.class, () -> w.world.renameSeries(w.formula.getId(), "Late"));
        }
        @Test void namesMustBeNewAndNotEmpty(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalArgumentException.class, () -> w.world.renameTeam(w.t(0), " "));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.renameTeam(w.t(0), "Team 0"));
            assertEquals("The name is already Team 0", e.getMessage());
        }
        @Test void foldedTeamsKeepTheirLastName(){
            TestWorld w = offseason();
            w.toStep(4);
            w.fold(w.t(2));
            assertThrows(IllegalArgumentException.class, () -> w.world.renameTeam(w.t(2), "Ghost"));
        }
        @Test void earlierNamesSurviveASave(){
            TestWorld w = offseason();
            w.toStep(4);
            w.world.renameTeam(w.t(0), "Works Team");
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals("Team 0", loaded.team(w.t(0)).getName(YEAR));
            assertEquals("Works Team", loaded.team(w.t(0)).getName());
        }
    }

    @Nested class ScoringSystems {
        // Two series share "Simple"; switching one leaves the other, and past results keep theirs
        @Test void aSharedSystemIsNeverEditedSeriesSwitchOneByOne(){
            TestWorld w = offseason();
            w.toStep(4);
            Series junior = w.world.addSeries("Junior", w.pyramid.getID(), 2, 2, 3, 5, w.simple.getId(), RaceLength.laps(10));
            assertEquals(junior.getScoringSystemId(), w.formula.getScoringSystemId());
            // 1.3.1: not until the new teams are in and the grids are known
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.changeScoringSystem(w.formula.getId(), w.bonus.getId()));
            assertTrue(e.getMessage().startsWith("Changing a scoring system"), e.getMessage());
            assertThrows(IllegalStateException.class, () -> w.world.addScoringSystem("Early", List.of(10), 0, 0, 0));
            for(PlannedTeam p : w.plan())
                w.world.addRequiredTeam("New " + w.world.teams().size(), p.seriesId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            w.toStep(5);
            ScoringSystem copy = w.world.addScoringSystem("Simple without 6th", List.of(10, 6, 4, 3, 2), 0, 0, 0);
            w.world.changeScoringSystem(w.formula.getId(), copy.getId());
            assertEquals(copy.getId(), w.formula.getScoringSystemId());
            assertEquals(w.simple.getId(), junior.getScoringSystemId());
            assertEquals(w.simple.getId(), w.world.resultOf(w.formula.getId(), YEAR, 1).get().getScoringSystemId());
            assertEquals(List.of(10, 6, 4, 3, 2, 1), w.world.scoringSystem(w.simple.getId()).getRacePoints());
        }
    }

    @Nested class TeamLimits {
        @Test void aRaisedMinimumBringsRequiredTeams(){
            TestWorld w = offseason();
            w.toStep(4);
            w.world.changeTeamLimits(w.formula.getId(), 4, 6);
            List<PlannedTeam> plan = w.world.planNewTeams(TestWorld.NO_EXPANSION);
            assertEquals(List.of(new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.REQUIRED)), plan);
        }
        @Test void aLoweredMaximumRemovesNobodyButStopsExpansion(){
            TestWorld w = new TestWorld();
            Organization extra = w.world.addOrganization("Org 3", ManagementStyle.NEUTRAL, 10_000_000);
            w.teams.add(w.world.addStartingTeam("Team 3", w.formula.getId(), extra.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL));
            for(int i = 0; i < 2; i++)
                w.drivers.add(w.world.addDriver("Extra " + i, 2000, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.signFullGrid();
            w.signRace(w.d(6), w.t(3), 1);
            w.signRace(w.d(7), w.t(3), 1);
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(4);
            w.world.changeTeamLimits(w.formula.getId(), 3, 3);   // four teams race on
            assertTrue(w.world.planNewTeams(TestWorld.ALWAYS_EXPAND).isEmpty());
            w.signFullGrid();
            w.signRace(w.d(6), w.t(3), 1);
            w.signRace(w.d(7), w.t(3), 1);
            assertDoesNotThrow(() -> w.start(1));
            assertEquals(4, w.world.activeTeamsIn(w.formula.getId()).size());
        }
        @Test void theFloorAndOrderStillHold(){
            TestWorld w = offseason();
            w.toStep(4);
            int floor = w.world.getRules().universe().minTeamsFloor();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.changeTeamLimits(w.formula.getId(), floor - 1, 5));
            assertEquals("Minimum teams must be at least " + floor, e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.changeTeamLimits(w.formula.getId(), 5, 4));
        }
        @Test void notOnceNewTeamsArePlanned(){
            TestWorld w = offseason();
            w.plan();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.changeTeamLimits(w.formula.getId(), 4, 6));
            assertEquals("Changing a series' team limits happens before new teams are planned this offseason", e.getMessage());
            assertDoesNotThrow(() -> w.world.renameSeries(w.formula.getId(), "Still possible"));
        }
        @Test void inSetupOnlyBeforeTheDrivers(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.changeTeamLimits(w.formula.getId(), 3, 6));
            assertEquals("The drivers are generated, so the teams are fixed until the first offseason", e.getMessage());
            World empty = new World(Rules.defaults(), YEAR);
            empty.addPyramid("World", 1.0);
            empty.addScoringSystem("Simple", List.of(10, 6, 4), 0, 0, 0);
            Series s = empty.addSeries("Formula", 0, 1, 2, 3, 5, 0, RaceLength.laps(10));
            empty.changeTeamLimits(s.getId(), 4, 8);
            empty.changeCarsPerTeam(s.getId(), 3);
            assertEquals(4, s.getMinTeams());
            assertEquals(8, s.getMaxTeams());
            assertEquals(3, s.getCarsPerTeam());
        }
    }

    @Nested class CarsPerTeam {
        // Every driver signed for two seasons, so all are still under contract at step 4
        private TestWorld twoSeasonGrid(){
            TestWorld w = new TestWorld();
            for(int i = 0; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 2);
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(4);
            return w;
        }
        @Test void fewerCarsEachTeamKeepsItsHighestRated(){
            TestWorld w = twoSeasonGrid();
            w.world.changeCarsPerTeam(w.formula.getId(), 1);
            for(int team = 0; team < 3; team++){
                long kept = w.d(team * 2), cut = w.d(team * 2 + 1);   // ratings fall with the driver number
                assertEquals(List.of(kept), w.world.raceDriversOf(w.t(team), YEAR + 1, 1));
                SeatContract lost = w.world.contractsOfDriver(cut).get(0);
                assertEquals(ContractEndReason.SEAT_REMOVED, lost.getEndReason().get());
                assertEquals(YEAR + 1, lost.getTerminatedSeason());
                assertEquals(DriverStatus.FREE_AGENT, w.world.driver(cut).getStatus());
                assertEquals(0, w.world.openRaceSeats(w.t(team)));
            }
        }
        @Test void moreCarsOpenSeatsForTheMarket(){
            TestWorld w = twoSeasonGrid();
            w.world.changeCarsPerTeam(w.formula.getId(), 3);
            assertEquals(1, w.world.openRaceSeats(w.t(0)));
            assertTrue(w.world.contractsOfTeam(w.t(0)).stream().noneMatch(SeatContract::isTerminated));
        }
        @Test void seatRemovalsHappenOnlyThroughTheSeriesChange(){
            TestWorld w = twoSeasonGrid();
            long contract = w.world.contractsOfDriver(w.d(1)).get(0).getId();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.terminateContract(contract, ContractEndReason.SEAT_REMOVED));
            assertEquals("Seat removed contract endings happen automatically", e.getMessage());
        }
    }

    @Nested class RaceLengths {
        @Test void eachSeriesHasItsOwn(){
            TestWorld w = offseason();
            w.toStep(4);
            Series junior = w.world.addSeries("Junior", w.pyramid.getID(), 2, 2, 3, 5, w.simple.getId(), RaceLength.laps(10));
            w.world.changeRaceLength(w.formula.getId(), RaceLength.distanceKm(300));
            assertEquals(RaceLength.distance(300_000), w.formula.getRaceLength());
            assertEquals(RaceLength.laps(10), junior.getRaceLength());
            assertEquals(60, w.world.resultOf(w.formula.getId(), YEAR, 1).get().getTotalLaps());   // the past keeps its laps
        }
        @Test void newRacesUseTheNewLength(){
            TestWorld w = offseason();
            w.toStep(4);
            w.world.changeRaceLength(w.formula.getId(), RaceLength.laps(25));
            w.signFullGrid();
            w.start(1);
            w.defaultLineups();
            RaceResult result = new io.rollingstart.engine.RaceSimulator(new RandomDiceRoller(new Random(4))).runRace(w.world, w.formula.getId());
            assertEquals(25, result.getTotalLaps());
            assertFalse(w.world.resultOf(w.formula.getId(), YEAR, 1).get().getTotalLaps() == 25);
        }
    }

    @Nested class OneRaceLengths {
        // Round 2 of Formula is a 6-hour race; round 1 uses the series' 300 km
        private TestWorld withLongRound(){
            TestWorld w = offseason();
            w.toStep(5);
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId(), w.road.getId())),
                Map.of(w.formula.getId(), Map.of(2, RaceLength.hours(6))));
            return w;
        }
        @Test void aRaceCanHaveItsOwnLength(){
            TestWorld w = withLongRound();
            assertEquals(Map.of(w.formula.getId(), Map.of(2, RaceLength.hours(6))), w.world.upcomingRaceLengths());
            w.signFullGrid();
            w.start(2);
            assertEquals(RaceLength.distanceKm(300), w.world.raceLengthFor(w.formula.getId(), YEAR + 1, 1));
            assertEquals(RaceLength.hours(6), w.world.raceLengthFor(w.formula.getId(), YEAR + 1, 2));
            assertEquals(60, w.world.totalLapsFor(w.formula.getId(), YEAR + 1, 1));
            assertEquals(252, w.world.totalLapsFor(w.formula.getId(), YEAR + 1, 2));   // 6 hours of 85.7 s laps at 210 km/h
            w.runRound();
            w.defaultLineups();
            RaceResult result = new io.rollingstart.engine.RaceSimulator(new RandomDiceRoller(new Random(3))).runRace(w.world, w.formula.getId());
            assertEquals(252, result.getTotalLaps());
        }
        @Test void onlyRoundsOnTheCalendar(){
            TestWorld w = offseason();
            w.toStep(5);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId())),
                Map.of(w.formula.getId(), Map.of(2, RaceLength.laps(500)))));
            assertEquals("Series " + w.formula.getId() + " has no race in round 2", e.getMessage());
        }
        @Test void lengthsSurviveASaveAndAreSuggestedNextYear(){
            TestWorld w = withLongRound();
            World saved = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(Map.of(w.formula.getId(), Map.of(2, RaceLength.hours(6))), saved.upcomingRaceLengths());
            w.signFullGrid();
            w.start(2);
            w.runRound();
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(RaceLength.hours(6), loaded.raceLengthFor(w.formula.getId(), YEAR + 1, 2));
            assertEquals(Map.of(w.formula.getId(), Map.of(2, RaceLength.hours(6))), io.rollingstart.engine.OffseasonRunner.suggestedRaceLengths(w.world));
        }
        // A long race retires more cars: the result is checked against the scaled roll table
        @Test void longRacesUseTheWiderDnfRange(){
            TestWorld w = withLongRound();
            w.signFullGrid();
            w.start(2);
            w.runRound();
            double km = 252 * 5.0;   // 8 × √(1260 ÷ 300) ≈ 16 DNF rolls: 3-18
            assertEquals(FinishStatus.DNF_CLASSIFIED, w.world.getRules().race().statusFor(15, km));
            assertEquals(FinishStatus.FINISHED, w.world.getRules().race().statusFor(15, 300));
            w.runRound(Map.of());   // entries built with the same scaled table are accepted
            assertEquals(2, w.world.completedRounds());
        }
    }

    @Test void nothingChangesDuringASeason(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(2);
        assertThrows(IllegalStateException.class, () -> w.world.renameTeam(w.t(0), "Mid-season"));
        assertThrows(IllegalStateException.class, () -> w.world.changeCarsPerTeam(w.formula.getId(), 1));
        assertThrows(IllegalStateException.class, () -> w.world.changeRaceLength(w.formula.getId(), RaceLength.laps(5)));
    }
}
