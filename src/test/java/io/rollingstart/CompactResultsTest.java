package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.rollingstart.engine.SeasonRunner;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 1.3.1 (save format 14): race entries are saved as rows of values. Nothing may be lost: every
// value reads back exactly, and saves from before (entries as objects) still load the same.
public class CompactResultsTest {
    @TempDir Path dir;
    private static final Gson PLAIN = new GsonBuilder().serializeNulls().create();
    private static final Gson ROWS = new GsonBuilder().registerTypeAdapterFactory(new RaceEntryRows()).create();

    // Formula in three stages, a season of six random races (retirements and disqualifications included)
    private static World played(){
        TestWorld w = new TestWorld();
        w.world.changeStages(w.formula.getId(), 3);
        w.signFullGrid();
        w.start(6);
        new SeasonRunner(new RandomDiceRoller(new Random(5))).finishSeason(w.world);
        return w.world;
    }

    private static JsonObject root(Path file) throws IOException {
        return JsonParser.parseString(new String(JsonWorldStore.gunzip(Files.readAllBytes(file)), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test void entriesAreSavedAsRows() throws IOException {
        Path file = dir.resolve("rows.rollingstart");
        new JsonWorldStore().save(played(), file);
        JsonObject root = root(file);
        assertEquals(WorldSave.FORMAT, root.get("format").getAsInt());
        JsonArray entry = root.getAsJsonArray("raceResults").get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonArray();
        assertEquals(RaceEntryRows.COLUMNS.size() - 3, entry.size());   // no stints without pit stops, no rolls without restarts, no laps led unless scored
    }

    @Test void aPlayedSeasonComesBackExactly() throws IOException {
        World world = played();
        Path file = dir.resolve("exact.rollingstart");
        new JsonWorldStore().save(world, file);
        assertEquals(PLAIN.toJson(world.toSave()), PLAIN.toJson(new JsonWorldStore().load(file).toSave()));
    }

    @Test void formatThirteenEntriesStillLoad() throws IOException {
        World world = played();
        Path file = dir.resolve("old.rollingstart");
        new JsonWorldStore().save(world, file);
        JsonObject root = root(file);
        root.addProperty("format", 13);
        root.add("raceResults", new Gson().toJsonTree(world.toSave().raceResults()));   // entries as objects, as 1.3.0 wrote them
        byte[] data = JsonWorldStore.gzip(root.toString().getBytes(StandardCharsets.UTF_8));
        Files.write(file, data);
        Files.writeString(JsonWorldStore.hashFileFor(file), JsonWorldStore.sha256(data) + "\n");
        assertTrue(root.getAsJsonArray("raceResults").get(0).getAsJsonObject().getAsJsonArray("entries").get(0).isJsonObject());
        JsonObject expected = PLAIN.toJsonTree(world.toSave()).getAsJsonObject(), loaded = PLAIN.toJsonTree(new JsonWorldStore().load(file).toSave()).getAsJsonObject();
        expected.remove("rules");   // converting from format 13 moves old default rule values on (format 16)
        loaded.remove("rules");
        assertEquals(expected, loaded);
    }

    @Test void nullsEmptyListsAndEveryDigitSurvive(){
        WorldSave.RaceEntrySave unfinished = new WorldSave.RaceEntrySave(7, 3, 0.1 + 0.2, -1e-9, 1.7976931348623157E308, 0.0,
            42, 123.456789012345, null, null, null, null, null, null, FinishStatus.DNS, null, 0, false, false, null, null, 0, 0, null, null, null);
        WorldSave.RaceEntrySave finished = new WorldSave.RaceEntrySave(8, 4, 1.59, -0.1, 1.5, 0.25, 60, 179.4, 7, 85, 7.39, 272.93, 38, 3_005_210L,
            FinishStatus.FINISHED, 1, 25, true, true, new ArrayList<>(Arrays.asList(3, null, 5)), List.of(), 10, 2, List.of(0, 20, 55, 23_100, 2, 18, 71, 0), List.of(44, 90), 12);
        for(WorldSave.RaceEntrySave e : List.of(unfinished, finished)){
            String row = ROWS.toJson(e);
            assertTrue(row.startsWith("["), row);
            assertEquals(e, ROWS.fromJson(row, WorldSave.RaceEntrySave.class));
        }
    }

    @Test void aShortRowReadsTheMissingEndAsEmpty(){
        WorldSave.RaceEntrySave e = ROWS.fromJson("[1,2,1.5,0,1.5,0,10,20.5,3,50,1.0,70.5,30,1000,\"FINISHED\",2,18,0,1]", WorldSave.RaceEntrySave.class);
        assertEquals(2, e.position());
        assertTrue(e.fastestLap());
        assertNull(e.stageRolls());
        assertEquals(0, e.car());
        assertNull(e.stints());
    }
}
