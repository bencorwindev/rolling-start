package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.MarketEngine;
import io.rollingstart.engine.RaceSimulator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.2: endurance seats. Formula (single-driver cars) and Sportscar (one car per team,
// two drivers: teams 3-5, drivers 6-11). Formula races weekends 1 and 3, Sportscar 1 and 2.
public class EnduranceSeatsTest {
    private static TestWorld world(){
        TestWorld w = TestWorld.beforeDrivers(Rules.defaults(), t -> {
            Pyramid endurance = t.world.addPyramid("Endurance", 0.5);
            Series sportscar = t.world.addSeries("Sportscar", endurance.getID(), 1, 1, 3, 4, t.simple.getId(), TestWorld.TEST_LENGTH);
            t.world.changeDriversPerCar(sportscar.getId(), 2);
            for(int i = 0; i < 3; i++)
                t.teams.add(t.world.addStartingTeam("Sports " + i, sportscar.getId(), t.world.addOrganization("Sports Org " + i, ManagementStyle.NEUTRAL, 10_000_000).getId(),
                    Nationality.FRA, 1.2, TestWorld.NEUTRAL));
        });
        for(int i = 0; i < 6; i++)
            w.drivers.add(w.world.addDriver("Sports driver " + i, 1998, Nationality.FRA, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
        w.signFullGrid();
        for(int i = 0; i < 6; i++)
            w.signRace(w.d(6 + i), w.t(3 + i / 2), 1);
        return w;
    }
    private static long sportscar(TestWorld w){
        return w.world.team(w.t(3)).getSeriesId();
    }
    private static SeatContract endurance(TestWorld w, long driver, long team){
        long pay = w.world.getRules().economy().minimumReserveSalary(w.world.minimumSalary(team));
        return w.world.addSeatContract(driver, team, ContractType.ENDURANCE, YEAR, List.of(pay), false, false, Optional.empty());
    }
    private static void start(TestWorld w){
        w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId(), w.road.getId()), sportscar(w), List.of(w.road.getId(), w.road.getId())),
            Map.of(), Map.of(w.formula.getId(), List.of(1, 3), sportscar(w), List.of(1, 2)));
        w.numberCars();
        w.world.startSeason();
    }

    @Nested class Signing {
        @Test void aSingleSeaterDriverJoinsAnEnduranceTeam(){
            TestWorld w = world();
            SeatContract c = endurance(w, w.d(0), w.t(3));
            assertEquals(ContractType.ENDURANCE, c.getType());
            assertEquals(List.of(w.d(6), w.d(7)), w.world.raceDriversOf(w.t(3), YEAR, 1));   // on top of the team's seats
        }
        @Test void onlyBetweenTheTwoKindsOfSeries(){
            TestWorld w = world();
            Exception notShared = assertThrows(IllegalArgumentException.class, () -> endurance(w, w.d(6), w.t(0)));
            assertEquals("Formula doesn't share cars, so it signs no endurance seats", notShared.getMessage());
            Exception enduranceDriver = assertThrows(IllegalArgumentException.class, () -> endurance(w, w.d(8), w.t(3)));
            assertTrue(enduranceDriver.getMessage().contains("needs a race seat in a series of single-driver cars"), enduranceDriver.getMessage());
        }
        @Test void oneATeamAndOneADriver(){
            TestWorld w = world();
            endurance(w, w.d(0), w.t(3));
            Exception team = assertThrows(IllegalArgumentException.class, () -> endurance(w, w.d(1), w.t(3)));
            assertEquals("Team 3 already has an endurance seat for that time", team.getMessage());
            assertThrows(IllegalArgumentException.class, () -> endurance(w, w.d(0), w.t(4)));
        }
    }

    @Nested class Racing {
        // Weekend 1: Formula races too, so the seat is empty; weekend 2: driver 0 joins car 1
        @Test void theMainSeatWinsClashes(){
            TestWorld w = world();
            endurance(w, w.d(0), w.t(3));
            start(w);
            w.defaultLineups();
            assertEquals(OptionalLong.empty(), w.world.lineupOf(w.t(3), YEAR, 1).get().getSeats().get(2));
            new RaceSimulator(new RandomDiceRoller(new Random(1))).runRound(w.world);
            w.defaultLineups();
            assertEquals(OptionalLong.of(w.d(0)), w.world.lineupOf(w.t(3), YEAR, 2).get().getSeats().get(2));
            RaceResult result = new RaceSimulator(new RandomDiceRoller(new Random(2))).runRace(w.world, sportscar(w));
            RaceEntry guest = result.getEntries().stream().filter(e -> e.driverId() == w.d(0)).findFirst().get();
            assertEquals(1, guest.car());
            assertEquals(3, result.crewOf(guest).size());   // the team's two drivers and driver 0
            assertTrue(w.world.liveDriverStandings(sportscar(w)).stream().anyMatch(s -> s.id() == w.d(0)));
        }
        @Test void theSeatMustBeUsedWhenTheDriverIsFree(){
            TestWorld w = world();
            endurance(w, w.d(0), w.t(3));
            start(w);
            w.defaultLineups();
            new RaceSimulator(new RandomDiceRoller(new Random(1))).runRound(w.world);
            Map<Long, List<OptionalLong>> lineups = new java.util.LinkedHashMap<>();
            for(Team team : w.world.activeTeamsIn(sportscar(w))){
                List<OptionalLong> seats = new ArrayList<>(w.world.raceDriversOf(team.getId(), YEAR, 2).stream().map(OptionalLong::of).toList());
                if(team.getId() == w.t(3))
                    seats.add(OptionalLong.empty());   // leaving the free endurance driver out
                lineups.put(team.getId(), seats);
            }
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setLineups(lineups));
            assertEquals("Driver 0 is free this weekend, so they join the team's first car", e.getMessage());
        }
    }

    @Nested class Market {
        @Test void theSecondaryMarketSignsDriversWithRoom(){
            TestWorld w = world();
            start(w);
            new io.rollingstart.engine.SeasonRunner(new RandomDiceRoller(new Random(3))).finishSeason(w.world);
            w.toStep(5);
            w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.road.getId(), w.road.getId()), sportscar(w), List.of(w.road.getId(), w.road.getId())),
                Map.of(), Map.of(w.formula.getId(), List.of(1, 3), sportscar(w), List.of(2, 4)));   // no clashes next year
            w.toStep(11);
            MarketEngine market = new MarketEngine(new RandomDiceRoller(new Random(6)));
            market.reserveMarket(w.world);
            List<SeatContract> signed = market.enduranceMarket(w.world);
            assertFalse(signed.isEmpty());
            for(SeatContract c : signed){
                assertEquals(ContractType.ENDURANCE, c.getType());
                assertEquals(w.formula.getId(), w.world.team(w.world.raceContractOf(c.getDriverId(), YEAR + 1, 1).get().getTeamId()).getSeriesId());
            }
            assertTrue(signed.size() <= 3);
        }
        @Test void enduranceSeatsSurviveASave(){
            TestWorld w = world();
            endurance(w, w.d(0), w.t(3));
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertEquals(Optional.of(w.d(0)), loaded.enduranceDriverOf(w.t(3), YEAR, 1));
        }
    }
}
