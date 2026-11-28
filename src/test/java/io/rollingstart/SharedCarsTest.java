package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.RaceSimulator;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.1: shared cars. Formula runs one car per team crewed by two drivers (drivers 0-1 in
// team 0's car, 2-3 in team 1's, 4-5 in team 2's).
public class SharedCarsTest {
    private static TestWorld ready(){
        TestWorld w = TestWorld.sharedCars();
        w.signFullGrid();
        w.start(2);
        w.defaultLineups();
        return w;
    }
    private static RaceResult race(TestWorld w, int seed){
        return new RaceSimulator(new RandomDiceRoller(new Random(seed))).runRace(w.world, w.formula.getId());
    }

    @Nested class Seats {
        @Test void seatsAreCarsTimesCrew(){
            TestWorld w = TestWorld.sharedCars();
            assertEquals(1, w.formula.getCarsPerTeam());
            assertEquals(2, w.formula.getDriversPerCar());
            assertEquals(2, w.formula.seatsPerTeam());
            World empty = new World(Rules.defaults(), YEAR);
            empty.addPyramid("World", 1.0);
            empty.addScoringSystem("Simple", List.of(10, 6, 4), 0, 0, 0);
            Series endurance = empty.addSeries("Endurance", 0, 1, 2, 3, 5, 0, TestWorld.TEST_LENGTH);
            Exception e = assertThrows(IllegalArgumentException.class, () -> empty.changeDriversPerCar(endurance.getId(), 4));
            assertEquals("Drivers per car must be from 1 to 3", e.getMessage());
            assertThrows(IllegalStateException.class, () -> w.world.changeDriversPerCar(w.formula.getId(), 3));   // drivers exist: fixed until the offseason
        }
        @Test void eachCarCarriesOneNumber(){
            TestWorld w = TestWorld.sharedCars();
            w.signFullGrid();
            w.world.setCalendars(w.calendars(1));
            assertEquals(List.of(w.d(0), w.d(2), w.d(4)), w.world.driversNeedingCarNumbers());   // the crews' first drivers
            w.numberCars();
            w.world.startSeason();
            w.defaultLineups();
            List<OptionalInt> numbers = w.world.lineupNumbers(w.t(0), YEAR, 1);
            assertEquals(numbers.get(0), numbers.get(1));
            assertTrue(numbers.get(0).isPresent());
        }
    }

    @Nested class Racing {
        @Test void aCrewSharesItsCarsResult(){
            TestWorld w = ready();
            RaceResult result = race(w, 1);
            assertEquals(6, result.getEntries().size());
            assertEquals(3, result.carLeads().size());
            for(RaceEntry lead : result.carLeads()){
                List<RaceEntry> crew = result.crewOf(lead);
                assertEquals(2, crew.size());
                assertEquals(crew.get(0).position(), crew.get(1).position());
                assertEquals(crew.get(0).points(), crew.get(1).points());
                assertTrue(lead.car() == 1);
            }
        }
        // Team 0's car: drivers rated 1.5 and 1.4 average 1.45, plus the team's 1.5
        @Test void theCarRatesAsItsCrewsAverage(){
            TestWorld w = ready();
            RaceResult result = race(w, 2);
            RaceEntry lead = result.getEntries().stream().filter(e -> e.driverId() == w.d(0)).findFirst().get();
            assertEquals(2.95, World.carEffectiveRating(result, lead), 1e-9);
            assertEquals(lead.qualifyingRoll() * 2.95, lead.qualifyingScore(), 0.01);
        }
        @Test void bothCrewMembersScoreButTheTeamCountsTheCarOnce(){
            TestWorld w = ready();
            RaceResult result = race(w, 3);
            RaceEntry winner = result.winner().get();
            List<RankedStanding> drivers = w.world.liveDriverStandings(w.formula.getId());
            for(RaceEntry member : result.crewOf(winner))
                assertEquals(winner.points(), drivers.stream().filter(s -> s.id() == member.driverId()).findFirst().get().points());
            RankedStanding team = w.world.liveTeamStandings(w.formula.getId()).stream().filter(s -> s.id() == winner.teamId()).findFirst().get();
            assertEquals(winner.points(), team.points());
            for(RaceEntry member : result.crewOf(winner))
                assertEquals(1, w.world.careerStats(member.driverId()).wins());
        }
        // Driver 1 is ill and team 0 has nobody to bring in: driver 0 races the car alone
        @Test void aCarRacesShortHandedWhenNobodyCanStandIn(){
            TestWorld w = TestWorld.sharedCars();
            w.signFullGrid();
            w.start(2);
            w.world.addAbsence(w.d(1), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.ILLNESS);
            w.defaultLineups();
            RaceResult result = race(w, 4);
            assertEquals(5, result.getEntries().size());
            RaceEntry alone = result.getEntries().stream().filter(e -> e.driverId() == w.d(0)).findFirst().get();
            assertEquals(1, result.crewOf(alone).size());
            assertEquals(3.0, World.carEffectiveRating(result, alone), 1e-9);   // 1.5 + 1.5
        }
        @Test void aCrewThatDisagreesIsRefused(){
            TestWorld w = ready();
            List<RaceEntry> entries = new ArrayList<>(race(w, 5).getEntries());
            RaceEntry second = entries.get(1);   // the winner's crewmate
            entries.set(1, new RaceEntry(second.driverId(), second.teamId(), second.driverRating(), second.driverTrackAdjustment(), second.teamRating(),
                second.teamTrackAdjustment(), second.qualifyingRoll(), second.qualifyingScore(), second.gridPosition(), second.raceRoll(), second.gridBonusPercent(),
                second.raceScore(), second.lapsCompleted(), second.raceTimeMillis(), second.status(), second.position(), second.points() + 1, second.pole(),
                second.fastestLap(), second.stageRolls(), second.stagePositions(), second.stagePoints(), second.car()));
            Exception e = assertThrows(IllegalArgumentException.class, () -> new RaceResult(99, YEAR, 1, w.formula.getId(), w.road.getId(), w.simple.getId(), 60, entries));
            assertEquals("A car's crew shares its result", e.getMessage());
        }
        @Test void aWholeSeasonRunsAndCloses(){
            TestWorld w = ready();
            race(w, 6);
            w.defaultLineups();
            race(w, 7);
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            SeriesStandings table = w.world.season(YEAR).finalStandings(w.formula.getId()).get();
            assertEquals(6, table.drivers().size());
            assertEquals(3, table.teams().size());
            assertEquals(table.drivers().get(0).points(), table.drivers().get(1).points());   // the champion crew, level
            assertTrue(table.sharedChampions());
            assertEquals(2, table.driverChampions().size());
            for(long champion : table.driverChampions())
                assertEquals(1, w.world.careerStats(champion).championships());   // both crew members are champions
        }
    }

    @Nested class BetweenSeasons {
        @Test void fewerDriversPerCarKeepsTheHighestRated(){
            TestWorld w = TestWorld.sharedCars();
            for(int i = 0; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 2);
            w.start(1);
            w.defaultLineups();
            race(w, 8);
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(4);
            w.world.changeDriversPerCar(w.formula.getId(), 1);
            assertEquals(List.of(w.d(0)), w.world.raceDriversOf(w.t(0), YEAR + 1, 1));
            assertEquals(ContractEndReason.SEAT_REMOVED, w.world.contractsOfDriver(w.d(1)).get(0).getEndReason().get());
        }
        @Test void crewsSurviveASave(){
            TestWorld w = ready();
            RaceResult result = race(w, 9);
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(2, loaded.series(w.formula.getId()).getDriversPerCar());
            assertEquals(result.getEntries(), loaded.resultOf(w.formula.getId(), YEAR, 1).get().getEntries());
        }
    }
}
