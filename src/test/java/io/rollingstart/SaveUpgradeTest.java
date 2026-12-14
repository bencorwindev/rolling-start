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

    // Format 8 had no running costs; 1.3 adds them and caps the balances that piled up without them
    @Test void formatEightSavesGetRunningCostsAndCappedBalances() throws Exception {
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(1);
        w.runRound(0, 1, 2, 3, 4, 5);
        w.world.closeSeason(new RandomDiceRoller(new java.util.Random(1)));
        w.world.settleSeasonFinances(w.o(0), java.util.Map.of(w.t(0), 0L));
        long before = w.world.organization(w.o(0)).getBalance();
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        World current = new JsonWorldStore().load(write(root.deepCopy(), "Nine"));
        assertEquals(before, current.organization(w.o(0)).getBalance());   // today's saves keep their money

        root.addProperty("format", 8);
        root.getAsJsonObject("rules").getAsJsonObject("economy").remove("runningCostBase");
        root.getAsJsonObject("rules").getAsJsonObject("economy").remove("runningCostPerCar");
        for(JsonElement f : root.getAsJsonArray("finances"))
            for(JsonElement t : f.getAsJsonObject().getAsJsonArray("teams"))
                t.getAsJsonObject().remove("runningCosts");
        World loaded = new JsonWorldStore().load(write(root, "Eight"));
        assertEquals(0.65, loaded.getRules().economy().runningCostBase());
        assertEquals(0.25, loaded.getRules().economy().runningCostPerCar());
        assertEquals(0, loaded.financesFor(w.o(0), YEAR).get().teams().get(0).runningCosts());
        for(Organization o : loaded.organizations())
            assertEquals(3 * loaded.organizationDebtThreshold(o.getId()), o.getBalance());   // $10M+ down to 3 x $500k
    }

    // Format 9 had tier income 2x (and 1.3 test builds a running cost base of 0.5); both move unless changed
    @Test void formatNineSavesGetTheNewTierIncome() throws Exception {
        TestWorld w = new TestWorld();
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        root.addProperty("format", 9);
        JsonObject economy = root.getAsJsonObject("rules").getAsJsonObject("economy");
        economy.addProperty("tierIncomeMultiplier", 2.0);
        economy.addProperty("runningCostBase", 0.5);
        economy.remove("topSeriesSize");   // before 2.0
        economy.addProperty("lowestTierDebtThreshold", 500_000);
        World loaded = new JsonWorldStore().load(write(root.deepCopy(), "Nine"));
        assertEquals(1.7, loaded.getRules().economy().tierIncomeMultiplier());   // 1.6 in 1.3, 1.7 in 2.0
        assertEquals(0.65, loaded.getRules().economy().runningCostBase());
        economy.addProperty("tierIncomeMultiplier", 2.5);   // someone's own value stays
        assertEquals(2.5, new JsonWorldStore().load(write(root, "Custom")).getRules().economy().tierIncomeMultiplier());
    }

    // Format 15: race pace over luck (1.3.1). New values from the defaults; old defaults move; changed values stay
    @Test void formatFifteenSavesMoveToPaceOverLuck() throws Exception {
        TestWorld w = new TestWorld();
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        root.addProperty("format", 15);
        JsonObject rules = root.getAsJsonObject("rules");
        rules.getAsJsonObject("race").remove("rollBase");
        rules.getAsJsonObject("contracts").remove("refuseWeakTeam");
        rules.getAsJsonObject("contracts").remove("weakTeamGap");
        rules.getAsJsonObject("progression").addProperty("teamReversionShare", 0.25);
        rules.getAsJsonObject("progression").addProperty("teamRandomRange", 0.15);
        rules.getAsJsonObject("market").addProperty("teamStrengthWeight", 0.5);
        rules.getAsJsonObject("timing").addProperty("gapFactor", 0.05);
        Rules loaded = new JsonWorldStore().load(write(root.deepCopy(), "Fifteen")).getRules();
        assertEquals(300, loaded.race().rollBase());
        assertEquals(0.5, loaded.contracts().refuseWeakTeam());
        assertEquals(0.5, loaded.contracts().weakTeamGap());
        assertEquals(0.10, loaded.progression().teamReversionShare());
        assertEquals(0.20, loaded.progression().teamRandomRange());
        assertEquals(2.0, loaded.market().teamStrengthWeight());
        assertEquals(0.11, loaded.timing().gapFactor());
        rules.getAsJsonObject("progression").addProperty("teamReversionShare", 0.3);   // someone's own value stays
        assertEquals(0.3, new JsonWorldStore().load(write(root, "Custom")).getRules().progression().teamReversionShare());
    }

    // Format 14 had no running cost car limit; it comes from the defaults (1.3.1)
    @Test void formatFourteenSavesGetTheRunningCostCarLimit() throws Exception {
        TestWorld w = new TestWorld();
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        root.addProperty("format", 14);
        root.getAsJsonObject("rules").getAsJsonObject("economy").remove("runningCostMaxCars");
        assertEquals(4, new JsonWorldStore().load(write(root, "Fourteen")).getRules().economy().runningCostMaxCars());
    }

    // Format 10 had no drop reference season; it comes from the defaults
    @Test void formatTenSavesGetTheDropReference() throws Exception {
        TestWorld w = new TestWorld();
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        root.addProperty("format", 10);
        root.getAsJsonObject("rules").getAsJsonObject("midSeason").remove("dropReferenceRaces");
        assertEquals(20, new JsonWorldStore().load(write(root, "Ten")).getRules().midSeason().dropReferenceRaces());
    }

    // 1.3: pathways and youth weights from the defaults; re-signing and rookie ages move only where
    // the save still had the old defaults; rookie ratings keep their old center (17)
    @Test void formatElevenSavesGetPathways() throws Exception {
        TestWorld w = new TestWorld();
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        root.addProperty("format", 11);
        JsonObject rules = root.getAsJsonObject("rules");
        for(String key : new String[]{"pathwayBonus", "pyramidScoutBonus", "reservePyramidBonus", "youthTierFrom", "youthAgeLimit", "youthBonus"})
            rules.getAsJsonObject("market").remove(key);
        rules.getAsJsonObject("contracts").addProperty("reSignBase", 0.60);
        JsonObject generation = rules.getAsJsonObject("generation");
        generation.remove("rookieRatingAge");
        generation.addProperty("rookieMinAge", 17);
        generation.add("rookieAgeWeights", new Gson().toJsonTree(java.util.List.of(1, 3, 3, 3, 1)));
        Rules loaded = new JsonWorldStore().load(write(root, "Eleven")).getRules();
        assertEquals(0.5, loaded.market().pyramidScoutBonus());
        assertEquals(1.0, loaded.market().reservePyramidBonus());
        assertEquals(0.5, loaded.market().youthBonus());
        assertEquals(0.78, loaded.contracts().reSignBase());
        assertEquals(14, loaded.generation().rookieMinAge());
        assertEquals(java.util.List.of(1, 1, 1), loaded.generation().rookieAgeWeights());
        assertEquals(17, loaded.generation().rookieRatingAge());

        rules.getAsJsonObject("contracts").addProperty("reSignBase", 0.65);   // the commissioner's own values stay
        generation.addProperty("rookieMinAge", 18);
        Rules custom = new JsonWorldStore().load(write(root, "Eleven custom")).getRules();
        assertEquals(0.65, custom.contracts().reSignBase());
        assertEquals(18, custom.generation().rookieMinAge());
        assertEquals(18, custom.generation().rookieRatingAge());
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
        game.saves().flush();   // 1.3.1: the autosave is written in the background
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
        game.saves().flush();   // 1.3.1: the autosave is written in the background
        JsonObject root = JsonParser.parseString(new String(JsonWorldStore.gunzip(Files.readAllBytes(dir.resolve("Old.rollingstart"))), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(WorldSave.FORMAT, root.get("format").getAsInt());
    }

    // 2.0: money by prestige. The top series of the first pyramid keeps its size; what others earned, owe and pay moves with theirs
    @Test void moneyMovesWithItsSeries() throws Exception {
        TestWorld w = new TestWorld();
        Series second = w.world.addSeries("Second", w.pyramid.getID(), 2, 2, 3, 5, w.simple.getId(), TestWorld.TEST_LENGTH);
        Organization lower = w.world.addOrganization("Lower", ManagementStyle.NEUTRAL, 1_000_000);
        Organization both = w.world.addOrganization("Both", ManagementStyle.NEUTRAL, 3_000_000);
        Team low = w.world.addStartingTeam("Low", second.getId(), lower.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
        w.world.addStartingTeam("Both 1", w.formula.getId(), both.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
        w.world.addStartingTeam("Both 2", second.getId(), both.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
        w.signRace(w.d(0), w.t(0), 1);
        w.signRace(w.d(1), low.getId(), 1);
        JsonObject root = JsonParser.parseString(new Gson().toJson(w.world.toSave())).getAsJsonObject();
        JsonObject economy = root.getAsJsonObject("rules").getAsJsonObject("economy");
        economy.remove("topSeriesSize");
        economy.addProperty("lowestTierDebtThreshold", 500_000);   // so Formula was $1M and Second $500k
        long salary = w.world.raceContractOf(w.d(1), TestWorld.YEAR, 1).get().salaryFor(TestWorld.YEAR), top = w.world.raceContractOf(w.d(0), TestWorld.YEAR, 1).get().salaryFor(TestWorld.YEAR);
        World loaded = new JsonWorldStore().load(write(root, "Prestige"));
        assertEquals(1_000_000, loaded.seriesSize(w.formula.getId()));
        assertEquals(350_000, loaded.seriesSize(second.getId()));
        assertEquals(700_000, loaded.organization(lower.getId()).getBalance());    // x 0.7
        assertEquals(2_700_000, loaded.organization(both.getId()).getBalance());   // x 1.35 / 1.5
        assertEquals(w.orgs.get(0).getBalance(), loaded.organization(w.o(0)).getBalance());
        assertEquals(top, loaded.raceContractOf(w.d(0), TestWorld.YEAR, 1).get().salaryFor(TestWorld.YEAR));
        assertEquals(Math.round(salary * 0.7), loaded.raceContractOf(w.d(1), TestWorld.YEAR, 1).get().salaryFor(TestWorld.YEAR));
        // once only
        java.nio.file.Path again = root(loaded);
        assertEquals(700_000, new JsonWorldStore().load(again).organization(lower.getId()).getBalance());
    }
    private java.nio.file.Path root(World world) throws Exception {
        return write(JsonParser.parseString(new Gson().toJson(world.toSave())).getAsJsonObject(), "Again");
    }
}
