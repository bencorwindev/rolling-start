package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.OffseasonRunner.Pause;
import io.rollingstart.engine.SeasonRunner;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// The commissioner shutting down a team or an organization at the additions pause
public class ShutdownTest {
    private static final OffseasonRunner RUNNER = new OffseasonRunner(new RandomDiceRoller(new Random(1)), TestWorld.NAMES);

    // Basic world with a junior series (organization 2 owns teams 2 and 5), one season played, at the additions pause
    private static TestWorld atAdditions(){
        TestWorld w = new TestWorld();
        w.addJunior();
        w.signFullGrid();
        w.signJuniorGrid();
        w.defaultRaces = 2;
        w.start(2);
        new SeasonRunner(new RandomDiceRoller(new Random(1))).finishSeason(w.world);
        assertEquals(Pause.ADDITIONS, RUNNER.advance(w.world));
        return w;
    }

    @Nested class Teams {
        @Test void aRichTeamCanBeShutDown(){
            TestWorld w = atAdditions();
            assertTrue(w.world.organization(w.o(0)).getBalance() > 0);
            w.world.shutDownTeam(w.t(0));
            Team team = w.world.team(w.t(0));
            assertEquals(TeamStatus.FOLDED, team.getStatus());
            assertTrue(team.isShutDown());
            assertEquals(TestWorld.YEAR, team.getFoldedSeason());
            int upcoming = TestWorld.YEAR + 1;
            for(SeatContract contract : w.world.contractsOfTeam(w.t(0)))
                assertFalse(contract.isActiveIn(upcoming, 1));
            assertTrue(w.world.organization(w.o(0)).isActive());   // it still has its junior team
            w.world.shutDownTeam(w.t(3));
            assertFalse(w.world.organization(w.o(0)).isActive());   // no teams left
        }
        @Test void theSeriesGetsARequiredTeam(){
            TestWorld w = atAdditions();
            w.world.shutDownTeam(w.t(0));   // Formula needs 3
            assertEquals(Pause.NEW_TEAMS, RUNNER.finishAdditions(w.world));
            assertTrue(w.world.pendingNewTeams().contains(new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.REQUIRED)));
        }
        @Test void notACutAndNoLimit(){
            TestWorld w = atAdditions();
            w.world.shutDownTeam(w.t(5));
            assertFalse(w.world.cutThisOffseason(w.o(2)));
            assertTrue(w.world.organization(w.o(2)).isActive());
            w.world.adjustBalance(w.o(2), -w.world.organizationDebtThreshold(w.o(2)) - 1 - w.world.organization(w.o(2)).getBalance());
            w.world.foldTeam(w.t(2));   // a cut over money is still allowed the same offseason
            assertTrue(w.world.cutThisOffseason(w.o(2)));
            assertFalse(w.world.team(w.t(2)).isShutDown());
        }
        @Test void onlyAtTheAdditionsPause(){
            TestWorld w = atAdditions();
            RUNNER.finishAdditions(w.world);
            assertThrows(IllegalStateException.class, () -> w.world.shutDownTeam(w.t(0)));   // on to the calendars
            TestWorld before = new TestWorld();
            assertThrows(IllegalStateException.class, () -> before.world.shutDownTeam(before.t(0)));
        }
        @Test void notTwice(){
            TestWorld w = atAdditions();
            w.world.shutDownTeam(w.t(5));
            assertThrows(IllegalArgumentException.class, () -> w.world.shutDownTeam(w.t(5)));
        }
    }

    @Nested class Organizations {
        @Test void everyTeamClosesAndSoDoesTheOrganization(){
            TestWorld w = atAdditions();
            w.world.shutDownOrganization(w.o(2));
            assertTrue(w.world.team(w.t(2)).isShutDown());
            assertTrue(w.world.team(w.t(5)).isShutDown());
            assertFalse(w.world.organization(w.o(2)).isActive());
            assertTrue(w.world.organization(w.o(1)).isActive());
            assertFalse(w.world.cutThisOffseason(w.o(2)));
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.shutDownOrganization(w.o(2)));
            assertEquals("Org 2 is already inactive", e.getMessage());
        }
        @Test void onlyAtTheAdditionsPause(){
            TestWorld w = atAdditions();
            RUNNER.finishAdditions(w.world);
            assertThrows(IllegalStateException.class, () -> w.world.shutDownOrganization(w.o(2)));
        }
    }

    @Nested class Saves {
        @Test void aShutdownIsKept(){
            TestWorld w = atAdditions();
            w.world.shutDownTeam(w.t(5));
            World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));
            assertTrue(loaded.team(w.t(5)).isShutDown());
            assertFalse(loaded.team(w.t(0)).isShutDown());
        }
        @Test void earlierFoldsReadAsCuts(){
            TestWorld w = atAdditions();
            w.world.shutDownTeam(w.t(5));
            JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
            for(JsonElement t : root.getAsJsonArray("teams"))
                t.getAsJsonObject().remove("shutDown");
            World loaded = World.restore(new Gson().fromJson(root, WorldSave.class));
            assertEquals(TeamStatus.FOLDED, loaded.team(w.t(5)).getStatus());
            assertFalse(loaded.team(w.t(5)).isShutDown());
        }
    }
}
