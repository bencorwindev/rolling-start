package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.server.Game;
import io.rollingstart.server.SaveManager;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// Saves written before car numbers, codes, abbreviations and the later rule groups (format 1)
public class SaveUpgradeTest {
    @TempDir Path dir;

    // A world two rounds into its season, saved the way a format-1 save looked
    private Path oldSave(String name) throws Exception {
        TestWorld w = new TestWorld();
        w.addJunior();
        w.signFullGrid();
        w.signJuniorGrid();
        w.start(4);
        w.runRound();
        w.runRound();
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        asFormatThree(root);
        root.addProperty("format", 1);
        root.remove("carNumbers");
        root.remove("newTeamPlan");
        JsonObject rules = root.getAsJsonObject("rules");
        rules.remove("academy");
        rules.remove("midSeason");
        rules.remove("carNumbers");
        rules.remove("hallOfFame");
        rules.getAsJsonObject("generation").remove("startingMinAge");
        rules.getAsJsonObject("generation").remove("startingAgeWeights");
        for(String list : new String[]{"pyramids", "series"})
            for(JsonElement e : root.getAsJsonArray(list))
                e.getAsJsonObject().remove("abbreviation");
        for(JsonElement e : root.getAsJsonArray("drivers"))
            e.getAsJsonObject().remove("code");
        byte[] data = JsonWorldStore.gzip(root.toString().getBytes(StandardCharsets.UTF_8));
        Path file = dir.resolve(name + ".rollingstart");
        Files.write(file, data);
        Files.writeString(JsonWorldStore.hashFileFor(file), JsonWorldStore.sha256(data) + "\n");
        return file;
    }

    // Before format 4: one race length per pyramid (taken here from its first series), no earlier names
    private static void asFormatThree(JsonObject root){
        for(JsonElement p : root.getAsJsonArray("pyramids")){
            JsonObject pyramid = p.getAsJsonObject();
            pyramid.remove("earlierNames");
            for(JsonElement s : root.getAsJsonArray("series"))
                if(s.getAsJsonObject().get("pyramidId").getAsLong() == pyramid.get("id").getAsLong() && !pyramid.has("raceLengthKind")){
                    pyramid.add("raceLengthKind", s.getAsJsonObject().get("raceLengthKind"));
                    pyramid.add("raceLengthValue", s.getAsJsonObject().get("raceLengthValue"));
                }
        }
        for(String list : new String[]{"series", "teams", "organizations"})
            for(JsonElement e : root.getAsJsonArray(list)){
                e.getAsJsonObject().remove("earlierNames");
                e.getAsJsonObject().remove("raceLengthKind");
                e.getAsJsonObject().remove("raceLengthValue");
            }
        root.addProperty("format", 3);
    }

    private Path write(JsonObject root, String name) throws Exception {
        byte[] data = JsonWorldStore.gzip(root.toString().getBytes(StandardCharsets.UTF_8));
        Path file = dir.resolve(name + ".rollingstart");
        Files.write(file, data);
        Files.writeString(JsonWorldStore.hashFileFor(file), JsonWorldStore.sha256(data) + "\n");
        return file;
    }

    // Format 3 kept one race length per pyramid; each of its series now starts with it
    @Test void formatThreeRaceLengthsMoveToEachSeries() throws Exception {
        TestWorld w = new TestWorld();
        w.addJunior();
        w.world.addSeries("Sprint", w.world.addPyramid("Sprint", 0.5).getID(), 1, 1, 3, 4, w.simple.getId(), RaceLength.laps(10));
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        asFormatThree(root);
        JsonObject world = root.getAsJsonArray("pyramids").get(0).getAsJsonObject();
        world.addProperty("raceLengthKind", "DISTANCE");
        world.addProperty("raceLengthValue", 305_000);
        World loaded = new JsonWorldStore().load(write(root, "Three"));
        assertEquals(RaceLength.distance(305_000), loaded.series(0).getRaceLength());
        assertEquals(RaceLength.distance(305_000), loaded.series(1).getRaceLength());   // Junior, same pyramid
        assertEquals(RaceLength.laps(10), loaded.series(2).getRaceLength());
        assertTrue(loaded.team(0).getEarlierNames().isEmpty());
        assertEquals("Team 0", loaded.team(0).getName(YEAR - 5));
    }

    // Format 4 had no per-race lengths and no DNF distance scaling; the defaults fill in
    @Test void formatFourSavesGetTheDnfScaling() throws Exception {
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(1);
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        root.addProperty("format", 4);
        root.remove("upcomingRaceLengths");
        for(JsonElement season : root.getAsJsonArray("seasons"))
            season.getAsJsonObject().remove("raceLengths");
        JsonObject race = root.getAsJsonObject("rules").getAsJsonObject("race");
        race.remove("dnfReferenceKm");
        race.remove("maxDnfRolls");
        World loaded = new JsonWorldStore().load(write(root, "Four"));
        assertEquals(300, loaded.getRules().race().dnfReferenceKm());
        assertEquals(25, loaded.getRules().race().maxDnfRolls());
        assertTrue(loaded.currentSeason().get().getRaceLengths().isEmpty());
    }

    // Format 5 had the 1.0 market and academy numbers; 1.1 moves every save to the new ones
    @Test void formatFiveSavesGetTheNewMarketNumbers() throws Exception {
        TestWorld w = new TestWorld();
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        root.addProperty("format", 5);
        JsonObject market = root.getAsJsonObject("rules").getAsJsonObject("market");
        market.addProperty("academyBonus", 0.15);
        market.addProperty("academyLoyalty", 0.3);
        market.remove("organizationBonus");
        market.remove("organizationLoyalty");
        com.google.gson.JsonArray offers = new com.google.gson.JsonArray();
        for(int n : new int[]{3, 3, 2, 2, 1, 1, 0, 0})
            offers.add(n);
        root.getAsJsonObject("rules").getAsJsonObject("academy").add("offersByStyle", offers);
        World loaded = new JsonWorldStore().load(write(root, "Five"));
        assertEquals(0.25, loaded.getRules().market().academyBonus());
        assertEquals(0.4, loaded.getRules().market().academyLoyalty());
        assertEquals(0.08, loaded.getRules().market().organizationBonus());
        assertEquals(0.15, loaded.getRules().market().organizationLoyalty());
        assertEquals(java.util.List.of(4, 4, 3, 3, 2, 2, 1, 0), loaded.getRules().academy().offersByStyle());
    }

    @Test void formatOneSavesLoad() throws Exception {
        World world = new JsonWorldStore().load(oldSave("Old"));
        assertEquals(Rules.defaults().hallOfFame(), world.getRules().hallOfFame());
        assertEquals(Rules.defaults().generation().startingAgeWeights(), world.getRules().generation().startingAgeWeights());
        assertEquals("WOR", world.pyramid(0).getAbbreviation());
        Set<String> codes = new HashSet<>();
        for(Driver d : world.drivers())
            assertTrue(codes.add(d.getCode()), "codes are unique");
        assertEquals(2, world.completedRounds());
        assertTrue(world.carNumbers().isEmpty());
        assertFalse(world.driversNeedingCarNumbers().isEmpty());
    }

    // The game numbers the cars on load, so the season carries on
    @Test void theGameNumbersTheCarsAndPlaysOn() throws Exception {
        oldSave("Old");
        Game game = new Game(new SaveManager(dir));
        game.load("Old");
        assertTrue(game.requireWorld().driversNeedingCarNumbers().isEmpty());
        assertEquals(12, game.requireWorld().carNumbers().size());   // two series, three teams each, two cars
        game.runRound();
        assertEquals(3, game.requireWorld().completedRounds());
        assertEquals(YEAR, game.requireWorld().currentSeason().get().getYear());
    }

    // Format 2 kept a subsidized salary without the subsidy; format 3 adds it in
    @Test void formatTwoSubsidizedSalariesBecomeFullPay() throws Exception {
        TestWorld w = new TestWorld();
        Driver prospect = w.world.addDriver("Prospect", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
        w.world.addAcademyContract(prospect.getId(), w.o(1));
        for(int i = 0; i < 5; i++)
            w.signRace(w.d(i), w.t(i / 2), 1);
        w.world.addSeatContract(prospect.getId(), w.t(2), ContractType.RACE, YEAR, java.util.List.of(300_000L), false, false,
            java.util.Optional.of(new SeatContract.Subsidy(w.o(1), java.util.List.of(100_000L))));
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        asFormatThree(root);
        root.addProperty("format", 2);
        for(JsonElement c : root.getAsJsonArray("seatContracts"))
            if(c.getAsJsonObject().get("subsidyAmounts") != null && !c.getAsJsonObject().get("subsidyAmounts").isJsonNull()){
                com.google.gson.JsonArray old = new com.google.gson.JsonArray();
                old.add(200_000L);   // the team's share only, as format 2 stored it
                c.getAsJsonObject().add("salaries", old);
            }
        byte[] data = JsonWorldStore.gzip(root.toString().getBytes(StandardCharsets.UTF_8));
        Path file = dir.resolve("Two.rollingstart");
        Files.write(file, data);
        Files.writeString(JsonWorldStore.hashFileFor(file), JsonWorldStore.sha256(data) + "\n");
        World loaded = new JsonWorldStore().load(file);
        SeatContract contract = loaded.raceContractOf(prospect.getId(), YEAR, 1).get();
        assertEquals(300_000L, contract.salaryFor(YEAR));
        assertEquals(100_000L, contract.subsidyFor(YEAR));
    }

    @Test void upgradedSavesAreWrittenInTheCurrentFormat() throws Exception {
        oldSave("Old");
        Game game = new Game(new SaveManager(dir));
        game.load("Old");
        game.autosave();
        JsonObject root = JsonParser.parseString(new String(JsonWorldStore.gunzip(Files.readAllBytes(dir.resolve("Old.rollingstart"))), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(WorldSave.FORMAT, root.get("format").getAsInt());
    }
}
