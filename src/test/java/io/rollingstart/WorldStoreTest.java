package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Consumer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class WorldStoreTest {
    @TempDir Path dir;
    private final WorldStore store = new JsonWorldStore();
    private static final Gson GSON = new Gson();

    private static String json(World world){
        return GSON.toJson(world.toSave());
    }

    private static List<OptionalLong> seats(Long... drivers){
        return java.util.Arrays.stream(drivers).map(d -> d == null ? OptionalLong.empty() : OptionalLong.of(d)).toList();
    }

    // A world exercising every kind of stored fact, part way into its second season:
    // academies, a reserve, a subsidy, a pay driver with a release clause, an illness,
    // a call-up chain, a closed season with standings, a fold, a retirement, an early
    // contract ending through retirement, a management change and a rating change.
    private static TestWorld richWorld(){
        TestWorld w = TestWorld.sharedOrganization();   // teams 0 and 1 share an organization, so the call-up chain is allowed
        Team fourth = w.world.addStartingTeam("Team 3", w.formula.getId(), w.o(0), Nationality.ITA, 1.2, new TrackAdjustments(0.2, -0.1));
        w.teams.add(fourth);
        Driver junior = w.world.addDriver("Junior", 2008, Nationality.BRA, Gender.MALE, 1.1, new TrackAdjustments(-0.1, 0.3), true);    // driver 6
        Driver funded = w.world.addDriver("Funded", 2007, Nationality.JPN, Gender.FEMALE, 1.0, TestWorld.NEUTRAL, false);                // driver 7
        w.drivers.add(junior);
        w.drivers.add(funded);
        w.toStep(9);
        w.world.addAcademyContract(junior.getId(), w.o(0));   // team 1's organization, for the call-up chain
        w.toStep(9);
        w.world.addAcademyContract(funded.getId(), w.o(2));
        w.world.addSeatContract(w.d(0), w.t(0), ContractType.RACE, YEAR + 1, TestWorld.salaries(2, 250_000), true, true, Optional.empty());
        for(int i = 1; i < 6; i++)
            w.signRace(w.d(i), w.t(i / 2), 1);
        w.world.addSeatContract(funded.getId(), fourth.getId(), ContractType.RACE, YEAR, TestWorld.salaries(1, TestWorld.MIN_SALARY), false, false,
            Optional.of(new SeatContract.Subsidy(w.o(2), List.of(75_000L))));
        w.signReserve(w.d(2), w.t(0));
        w.start(2);
        w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.ILLNESS);
        w.world.addAbsence(w.d(2), OptionalLong.of(w.t(1)), YEAR, 1, AbsenceReason.CALL_UP);
        w.setLineups(Map.of(w.t(0), seats(w.d(2), w.d(1)), w.t(1), seats(junior.getId(), w.d(3))));
        w.runRound(w.d(2), w.d(6), w.d(1), w.d(3), w.d(4), w.d(5), w.d(7));
        w.setLineups(Map.of(fourth.getId(), seats(funded.getId(), junior.getId())));   // the academy driver fills team 3's empty seat
        w.runRound(w.d(0), w.d(1), w.d(2), w.d(3), w.d(4), w.d(5), w.d(7), w.d(6));
        w.world.closeSeason(new RandomDiceRoller(new java.util.Random(3)));

        w.toStep(2);
        w.world.changeDriverRating(w.d(1), 1.75);
        w.toStep(3);
        w.world.retireDriver(w.d(5));
        w.world.retireDriver(w.d(0));                   // ends a contract early (two seasons, retired after one)
        w.fold(fourth.getId());
        w.world.changeManagementStyle(w.o(0), ManagementStyle.QUESTIONABLE);
        w.world.adjustBalance(w.o(2), -3_000_000);
        w.toStep(5);
        w.world.setCalendars(Map.of(w.formula.getId(), List.of(w.oval.getId(), w.road.getId())));
        w.signRace(w.d(1), w.t(0), 1);
        w.signRace(junior.getId(), w.t(0), 2);
        w.signRace(w.d(2), w.t(1), 1);
        w.signRace(w.d(3), w.t(1), 1);
        w.signRace(w.d(4), w.t(2), 1);
        w.signRace(funded.getId(), w.t(2), 1);
        w.toStep(12);
        new io.rollingstart.engine.ContractEngine(new FixedDiceRoller()).graduate(w.world);   // the junior's tier-1 seat is with his academy's team
        w.numberCars();
        w.world.startSeason();
        w.world.addAbsence(w.d(4), OptionalLong.of(w.t(2)), YEAR + 2, 1, AbsenceReason.INJURY);
        return w;
    }

    private Path saved(World world) throws IOException {
        Path file = dir.resolve("career.rollingstart");
        store.save(world, file);
        return file;
    }

    // Rewrites a save's JSON and gives it a correct hash, like someone recomputing the hash after editing
    private static void rewrite(Path file, Consumer<JsonObject> edit) throws IOException {
        JsonObject root = JsonParser.parseString(new String(JsonWorldStore.gunzip(Files.readAllBytes(file)), StandardCharsets.UTF_8)).getAsJsonObject();
        edit.accept(root);
        writeWithHash(file, JsonWorldStore.gzip(root.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static void writeWithHash(Path file, byte[] data) throws IOException {
        Files.write(file, data);
        Files.writeString(JsonWorldStore.hashFileFor(file), JsonWorldStore.sha256(data) + "\n");
    }

    @Nested class RoundTrip {
        @Test void everythingSurvives() throws IOException {
            TestWorld w = richWorld();
            World loaded = store.load(saved(w.world));
            assertEquals(json(w.world), json(loaded));
        }
        @Test void calculatedValuesAreRebuilt() throws IOException {
            TestWorld w = richWorld();
            World loaded = store.load(saved(w.world));
            assertEquals(World.Phase.IN_SEASON, loaded.phase());
            assertEquals(0, loaded.completedRounds());
            for(Driver driver : w.world.drivers()){
                assertEquals(driver.getStatus(), loaded.driver(driver.getId()).getStatus(), "status of driver " + driver.getId());
                assertEquals(w.world.careerStats(driver.getId()), loaded.careerStats(driver.getId()), "stats of driver " + driver.getId());
            }
            assertEquals(w.world.season(YEAR).finalStandings(w.formula.getId()), loaded.season(YEAR).finalStandings(w.formula.getId()));
            assertEquals(w.world.expectedPositions(YEAR + 1, w.formula.getId()), loaded.expectedPositions(YEAR + 1, w.formula.getId()));
            assertTrue(loaded.lineupOf(w.t(0), YEAR, 1).isPresent());
            assertEquals(w.world.organization(w.o(2)).getBalance(), loaded.organization(w.o(2)).getBalance());
            assertEquals(w.world.allFinances().size(), loaded.allFinances().size());
        }
        @Test void loadedWorldCarriesOn() throws IOException {
            TestWorld w = richWorld();
            TestWorld loaded = new TestWorld(w, store.load(saved(w.world)));
            loaded.runRound();
            loaded.runRound();
            loaded.world.closeSeason(new RandomDiceRoller(new java.util.Random(4)));
            assertEquals(World.Phase.OFFSEASON, loaded.world.phase());
            loaded.toStep(4);
            loaded.world.changeManagementStyle(loaded.o(0), ManagementStyle.NEUTRAL);
            assertThrows(IllegalStateException.class, () -> loaded.world.changeManagementStyle(loaded.o(0), ManagementStyle.QUESTIONABLE));
        }
        @Test void offseasonSaveRemembersStyleChange() throws IOException {
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new java.util.Random(5)));
            w.toStep(4);
            w.world.changeManagementStyle(w.o(0), ManagementStyle.CAUTIOUS);
            World loaded = store.load(saved(w.world));
            assertEquals(World.Phase.OFFSEASON, loaded.phase());
            assertThrows(IllegalStateException.class, () -> loaded.changeManagementStyle(w.o(0), ManagementStyle.NEUTRAL));
        }
        @Test void setupWorldRoundTrips() throws IOException {
            TestWorld w = new TestWorld();
            World loaded = store.load(saved(w.world));
            assertEquals(World.Phase.SETUP, loaded.phase());
            assertEquals(json(w.world), json(loaded));
        }
        @Test void customRulesSurvive() throws IOException {
            Rules d = Rules.defaults();
            Rules custom = new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), new UniverseRules(4, 0.5, 2), d.career(), d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame());
            World world = new World(custom, 1990);
            world.addPyramid("World", 1.0);
            world.addScoringSystem("Points", List.of(10, 6, 4), 0, 0, 0);
            world.addSeries("Formula", 0, 1, 2, 4, 6, 0, RaceLength.distanceKm(305));
            World loaded = store.load(saved(world));
            assertEquals(custom, loaded.getRules());
            assertEquals(1990, loaded.getFirstYear());
            assertEquals(RaceLength.distance(305_000), loaded.series(0).getRaceLength());
        }
        @Test void savingAgainReplacesTheSave() throws IOException {
            TestWorld w = new TestWorld();
            Path file = saved(w.world);
            w.world.addTrack("Harbour", Nationality.MCO, TrackType.STREET, 3300);
            store.save(w.world, file);
            assertEquals(3, store.load(file).tracks().size());
            assertFalse(Files.exists(JsonWorldStore.tempFor(file)));
        }
        @Test void saveIsCompressedJson() throws IOException {
            Path file = saved(new TestWorld().world);
            byte[] data = Files.readAllBytes(file);
            assertEquals((byte) 0x1f, data[0]);   // GZIP magic number
            assertEquals((byte) 0x8b, data[1]);
            String text = new String(JsonWorldStore.gunzip(data), StandardCharsets.UTF_8);
            assertTrue(text.startsWith("{\"format\":" + WorldSave.FORMAT + ","), text.substring(0, 20));
        }
    }

    @Nested class Rejection {
        @Test void missingFile(){
            assertThrows(NoSuchFileException.class, () -> store.load(dir.resolve("nothing.rollingstart")));
        }
        @Test void missingHash() throws IOException {
            Path file = saved(new TestWorld().world);
            Files.delete(JsonWorldStore.hashFileFor(file));
            Exception e = assertThrows(SaveRejectedException.class, () -> store.load(file));
            assertEquals("This save has no hash file (career.rollingstart.sha256), so it can't be checked and won't load", e.getMessage());
        }
        @Test void damagedData() throws IOException {
            Path file = saved(new TestWorld().world);
            byte[] data = Files.readAllBytes(file);
            data[data.length / 2] ^= 1;
            Files.write(file, data);
            Exception e = assertThrows(SaveRejectedException.class, () -> store.load(file));
            assertEquals("This save was edited or damaged and can't be loaded", e.getMessage());
        }
        @Test void editedWithoutNewHash() throws IOException {
            Path file = saved(new TestWorld().world);
            String hash = Files.readString(JsonWorldStore.hashFileFor(file));
            rewrite(file, root -> root.addProperty("firstYear", 1950));
            Files.writeString(JsonWorldStore.hashFileFor(file), hash);
            assertThrows(SaveRejectedException.class, () -> store.load(file));
        }
        @Test void editedHash() throws IOException {
            Path file = saved(new TestWorld().world);
            Files.writeString(JsonWorldStore.hashFileFor(file), "0".repeat(64));
            assertThrows(SaveRejectedException.class, () -> store.load(file));
        }
        @Test void newerFormat() throws IOException {
            Path file = saved(new TestWorld().world);
            rewrite(file, root -> root.addProperty("format", WorldSave.FORMAT + 1));
            Exception e = assertThrows(SaveRejectedException.class, () -> store.load(file));
            assertEquals("This save was made by a newer version of the game", e.getMessage());
        }
        @Test void missingFormat() throws IOException {
            Path file = saved(new TestWorld().world);
            rewrite(file, root -> root.remove("format"));
            Exception e = assertThrows(SaveRejectedException.class, () -> store.load(file));
            assertEquals("This save has an unknown format", e.getMessage());
        }
        @Test void unreadableData() throws IOException {
            Path file = dir.resolve("career.rollingstart");
            writeWithHash(file, "not a save".getBytes(StandardCharsets.UTF_8));
            Exception e = assertThrows(SaveRejectedException.class, () -> store.load(file));
            assertEquals("This save is damaged and can't be read", e.getMessage());
        }
        @Test void brokenReference() throws IOException {
            Path file = saved(new TestWorld().world);
            rewrite(file, root -> root.getAsJsonArray("teams").get(0).getAsJsonObject().addProperty("seriesId", 99));
            Exception e = assertThrows(SaveRejectedException.class, () -> store.load(file));
            assertEquals("This save is inconsistent and can't be loaded: No series with ID 99", e.getMessage());
        }
        @Test void idGap() throws IOException {
            Path file = saved(new TestWorld().world);
            rewrite(file, root -> root.getAsJsonArray("drivers").remove(0));
            Exception e = assertThrows(SaveRejectedException.class, () -> store.load(file));
            assertEquals("This save is inconsistent and can't be loaded: Saved driver IDs must run from 0 without gaps (found 1 where 0 belongs)", e.getMessage());
        }
        @Test void invalidModelValue() throws IOException {
            Path file = saved(new TestWorld().world);
            rewrite(file, root -> root.getAsJsonArray("drivers").get(0).getAsJsonObject().addProperty("rating", 9.0));
            assertThrows(SaveRejectedException.class, () -> store.load(file));
        }
    }

    @Nested class RulesChanges {
        // A save made under old rules still loads after the rules tighten: Rules are only checked on new actions
        @Test void oldFactsLoadUnderNewRules() throws IOException {
            TestWorld w = new TestWorld();
            w.signRace(w.d(0), w.t(0), 3);
            Path file = saved(w.world);
            rewrite(file, root -> root.getAsJsonObject("rules").getAsJsonObject("career").addProperty("maxRaceContractSeasons", 1));
            World loaded = store.load(file);
            assertEquals(1, loaded.getRules().career().maxRaceContractSeasons());
            assertEquals(3, loaded.raceContractOf(0, YEAR, 1).get().lengthInSeasons());
            assertThrows(IllegalArgumentException.class, () -> loaded.addSeatContract(1, 1, ContractType.RACE, YEAR + 1,
                TestWorld.salaries(2, TestWorld.MIN_SALARY), false, false, Optional.empty()));
        }
    }

    @Nested class InterruptedSaves {
        // Crash after the data moved but before the hash did: the next load finishes the save
        @Test void newHashWaitingIsUsed() throws IOException {
            TestWorld before = new TestWorld();
            Path file = saved(before.world);
            TestWorld after = new TestWorld();
            after.world.addTrack("Harbour", Nationality.MCO, TrackType.STREET, 3300);
            Path other = dir.resolve("other.rollingstart");
            store.save(after.world, other);
            Files.copy(other, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(JsonWorldStore.hashFileFor(other), JsonWorldStore.tempFor(JsonWorldStore.hashFileFor(file)));
            World loaded = store.load(file);
            assertEquals(3, loaded.tracks().size());
            assertFalse(Files.exists(JsonWorldStore.tempFor(JsonWorldStore.hashFileFor(file))));
            assertEquals(Files.readString(JsonWorldStore.hashFileFor(other)), Files.readString(JsonWorldStore.hashFileFor(file)));
        }
        // Crash before either move: the old save is untouched and still loads
        @Test void leftoverTempFilesAreIgnored() throws IOException {
            TestWorld w = new TestWorld();
            Path file = saved(w.world);
            Files.writeString(JsonWorldStore.tempFor(file), "half written");
            Files.writeString(JsonWorldStore.tempFor(JsonWorldStore.hashFileFor(file)), "f".repeat(64));
            assertEquals(json(w.world), json(store.load(file)));
        }
    }
}
