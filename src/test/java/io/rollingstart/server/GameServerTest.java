package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class GameServerTest {
    @TempDir Path dir;
    private GameServer server;
    private final CountDownLatch quit = new CountDownLatch(1);
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach void start() throws Exception {
        server = new GameServer(new Game(new SaveManager(dir)), 0, quit::countDown);
        server.start();
    }
    @AfterEach void stop(){
        server.stop();
    }

    private HttpResponse<String> call(String path, String body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path));
        if(token != null)
            request.header("X-Token", token);
        if(body != null)
            request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
    private JsonElement get(String path) throws Exception {
        HttpResponse<String> response = call("/api" + path, null, server.token());
        assertEquals(200, response.statusCode(), response.body());
        return JsonParser.parseString(response.body());
    }
    private JsonObject post(String path, String body) throws Exception {
        HttpResponse<String> response = call("/api" + path, body, server.token());
        assertEquals(200, response.statusCode(), response.body());
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    @Test void servesThePage() throws Exception {
        HttpResponse<String> page = call("/", null, null);
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("<title>Rolling Start</title>"));
        assertEquals(200, call("/app.js", null, null).statusCode());
        assertEquals(404, call("/../pom.xml", null, null).statusCode());
        assertEquals(404, call("/missing.js", null, null).statusCode());
    }

    @Test void theApiNeedsTheToken() throws Exception {
        assertEquals(403, call("/api/state", null, null).statusCode());
        assertEquals(403, call("/api/state", null, "wrong").statusCode());
        assertEquals(200, call("/api/state", null, server.token()).statusCode());
    }

    // A page from another site resolving to 127.0.0.1 still sends its own Host
    @Test void otherHostNamesAreRefused() throws Exception {
        try(Socket socket = new Socket(InetAddress.getLoopbackAddress(), server.port())){
            OutputStream out = socket.getOutputStream();
            out.write(("GET /api/state HTTP/1.1\r\nHost: evil.example:" + server.port() + "\r\nX-Token: " + server.token() + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = socket.getInputStream();
            String response = new String(in.readAllBytes(), StandardCharsets.US_ASCII);
            assertTrue(response.startsWith("HTTP/1.1 403"), response);
        }
    }

    @Test void actionsMustBePosts() throws Exception {
        post("/new-quick", "{\"name\":\"Test\"}");
        HttpResponse<String> response = call("/api/round", null, server.token());
        assertEquals(400, response.statusCode());
    }

    @Test void aWholeSeasonAndOffseason() throws Exception {
        JsonObject state = get("/state").getAsJsonObject();
        assertFalse(state.get("open").getAsBoolean());

        state = post("/new-quick", "{\"name\":\"Career One\"}");
        assertEquals("IN_SEASON", state.get("pause").getAsString());
        long seriesId = state.getAsJsonArray("series").get(0).getAsJsonObject().get("id").getAsLong();

        state = post("/round", "{}");
        assertEquals(1, state.get("completedRounds").getAsInt());
        JsonObject standings = get("/standings?series=" + seriesId).getAsJsonObject();
        int racers = standings.getAsJsonArray("drivers").size();
        assertTrue(racers >= 17 && racers <= 20, "racers " + racers);   // an injury can leave a seat empty
        JsonObject results = get("/results?series=" + seriesId + "&round=1").getAsJsonObject();
        assertEquals(racers, results.getAsJsonArray("entries").size());
        assertFalse(results.getAsJsonArray("entries").get(0).getAsJsonObject().get("number").isJsonNull());

        state = post("/finish-season", "{}");
        assertEquals("ADDITIONS", state.get("pause").getAsString());
        assertTrue(get("/standings?series=" + seriesId).getAsJsonObject().get("final").getAsBoolean());

        state = post("/offseason/finish-additions", "{}");
        while(state.get("pause").getAsString().equals("NEW_TEAMS")){
            JsonObject pending = get("/offseason/pending-teams").getAsJsonArray().get(0).getAsJsonObject();
            JsonObject team = pending.getAsJsonArray("teams").get(0).getAsJsonObject();
            state = post("/offseason/name-team", "{\"seriesId\":" + team.get("seriesId") + ",\"kind\":\"" + team.get("kind").getAsString()
                + "\",\"name\":\"Newcomer " + System.nanoTime() + "\",\"nationality\":\"FRA\",\"organizationName\":\"Fresh Org " + System.nanoTime() + "\"}");
        }
        assertEquals("CALENDARS", state.get("pause").getAsString());

        JsonArray suggested = get("/offseason/suggested-calendars").getAsJsonObject().getAsJsonArray("series");
        JsonObject calendars = new JsonObject();
        for(JsonElement s : suggested)
            calendars.add(s.getAsJsonObject().get("id").getAsString(), s.getAsJsonObject().get("tracks"));
        JsonObject request = new JsonObject();
        request.add("calendars", calendars);
        state = post("/offseason/calendars", request.toString());
        assertEquals("IN_SEASON", state.get("pause").getAsString());
        assertEquals(0, state.get("completedRounds").getAsInt());

        // Autosaved: a fresh server loads it
        server.stop();
        server = new GameServer(new Game(new SaveManager(dir)), 0, quit::countDown);
        server.start();
        JsonArray saves = get("/saves").getAsJsonArray();
        assertEquals("Career One", saves.get(0).getAsJsonObject().get("name").getAsString());
        state = post("/load", "{\"name\":\"Career One\"}");
        assertEquals("IN_SEASON", state.get("pause").getAsString());
    }

    // Build a universe from nothing through the setup endpoints, then race
    @Test void buildYourOwnUniverse() throws Exception {
        JsonObject state = post("/new-universe", "{\"name\":\"Built\",\"year\":2030}");
        assertEquals("SETUP", state.get("pause").getAsString());
        assertEquals(2030, state.get("year").getAsInt());

        JsonObject universe = post("/universe/pyramid", "{\"name\":\"Open Wheel\",\"prestige\":1}");
        assertEquals("OW", universe.getAsJsonArray("pyramids").get(0).getAsJsonObject().get("abbreviation").getAsString());
        post("/universe/scoring", "{\"name\":\"Simple\",\"points\":[10,6,4,3,2,1],\"pole\":0,\"fastestLap\":0,\"fastestLapCutoff\":0}");
        universe = post("/universe/series", "{\"name\":\"Formula\",\"pyramidId\":0,\"tier\":1,\"carsPerTeam\":2,\"minTeams\":3,\"maxTeams\":5,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":20}");
        assertFalse(universe.get("canGenerateDrivers").getAsBoolean());
        post("/universe/track", "{\"name\":\"Lakeside\",\"country\":\"CAN\",\"type\":\"ROAD\",\"lengthMetres\":5000}");
        post("/setup/team", "{\"seriesId\":0,\"name\":\"Alpha\",\"nationality\":\"GBR\",\"organizationName\":\"Alpha Group\"}");
        post("/setup/team", "{\"seriesId\":0,\"name\":\"Beta\",\"nationality\":\"ITA\",\"organizationName\":\"Beta Group\"}");
        universe = post("/setup/team", "{\"seriesId\":0,\"name\":\"Mistake\",\"nationality\":\"GBR\",\"organizationName\":\"Mistake Group\"}");
        assertEquals(3, universe.getAsJsonArray("organizations").size());
        universe = post("/setup/remove-team", "{\"teamId\":2}");
        assertEquals(2, universe.getAsJsonArray("teams").size());
        assertEquals(2, universe.getAsJsonArray("organizations").size());
        post("/universe/series", "{\"name\":\"Oops\",\"pyramidId\":0,\"tier\":2,\"carsPerTeam\":2,\"minTeams\":3,\"maxTeams\":5,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":20}");
        universe = post("/setup/remove-series", "{\"seriesId\":1}");
        assertEquals(1, universe.getAsJsonArray("series").size());
        universe = post("/setup/team", "{\"seriesId\":0,\"name\":\"Alpha B\",\"nationality\":\"GBR\",\"organizationId\":0}");
        assertEquals(2, universe.getAsJsonArray("organizations").size());
        assertTrue(universe.get("canGenerateDrivers").getAsBoolean());

        universe = post("/setup/generate-drivers", "{}");
        assertTrue(universe.get("drivers").getAsInt() >= 6);
        assertFalse(universe.get("canAddTeams").getAsBoolean());
        assertEquals(400, call("/api/setup/team", "{\"seriesId\":0,\"name\":\"Late\",\"nationality\":\"GBR\",\"organizationName\":\"Late\"}", server.token()).statusCode());
        universe = post("/universe/track", "{\"name\":\"Late\",\"country\":\"CAN\",\"type\":\"ROAD\",\"lengthMetres\":5000}");   // tracks stay open
        long late = universe.getAsJsonArray("tracks").get(universe.getAsJsonArray("tracks").size() - 1).getAsJsonObject().get("id").getAsLong();
        universe = post("/universe/edit-track", "{\"trackId\":" + late + ",\"name\":\"Late Park\",\"country\":\"USA\",\"type\":\"OVAL\",\"lengthMetres\":2400}");   // 1.3
        JsonObject lateTrack = universe.getAsJsonArray("tracks").get(universe.getAsJsonArray("tracks").size() - 1).getAsJsonObject();
        assertEquals("Late Park", lateTrack.get("name").getAsString());
        assertEquals("OVAL", lateTrack.get("type").getAsString());
        assertFalse(lateTrack.get("used").getAsBoolean());
        universe = post("/universe/track", "{\"name\":\"Oops\",\"country\":\"CAN\",\"type\":\"ROAD\",\"lengthMetres\":5000}");
        long oops = universe.getAsJsonArray("tracks").get(universe.getAsJsonArray("tracks").size() - 1).getAsJsonObject().get("id").getAsLong();
        universe = post("/universe/remove-track", "{\"trackId\":" + oops + "}");
        assertEquals(late, universe.getAsJsonArray("tracks").get(universe.getAsJsonArray("tracks").size() - 1).getAsJsonObject().get("id").getAsLong());
        assertEquals(400, call("/api/universe/series", "{\"name\":\"Late Series\",\"pyramidId\":0,\"tier\":2,\"carsPerTeam\":1,\"minTeams\":2,\"maxTeams\":4,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":30}", server.token()).statusCode());

        // 2.1: the calendar draft is kept in the save until the start
        String draft = "{\"calendars\":{\"0\":[0," + late + "]},\"weekends\":{\"0\":[2,5]}}";
        post("/setup/calendar-draft", "{\"draft\":" + draft + "}");
        assertEquals(400, call("/api/setup/calendar-draft", "{\"draft\":[1,2]}", server.token()).statusCode());
        post("/load", "{\"name\":\"Built\"}");
        assertEquals(JsonParser.parseString(draft), get("/universe").getAsJsonObject().get("calendarDraft"));

        HttpResponse<String> empty = call("/api/setup/start", "{\"calendars\":{\"0\":[]}}", server.token());
        assertEquals(400, empty.statusCode());
        state = post("/setup/start", "{\"calendars\":{\"0\":[0," + late + "]}}");
        assertEquals("IN_SEASON", state.get("pause").getAsString());
        assertFalse(get("/universe").getAsJsonObject().has("calendarDraft"));   // gone with the start
        assertEquals(400, call("/api/setup/calendar-draft", "{\"draft\":" + draft + "}", server.token()).statusCode());
        state = post("/round", "{}");
        assertEquals(1, state.get("completedRounds").getAsInt());
    }

    // 1.3: a karting universe with random teams and a driver of the user's own
    @Test void aKartingUniverseWithRandomTeamsAndAnAddedDriver() throws Exception {
        post("/new-universe", "{\"name\":\"Karts\",\"year\":2030}");
        post("/universe/pyramid", "{\"name\":\"Karting\",\"prestige\":1}");
        post("/universe/scoring", "{\"name\":\"Simple\",\"points\":[10,6,4,3,2,1],\"pole\":0,\"fastestLap\":0,\"fastestLapCutoff\":0}");
        JsonObject universe = post("/universe/series", "{\"name\":\"Karts\",\"pyramidId\":0,\"tier\":1,\"carsPerTeam\":2,\"minTeams\":3,\"maxTeams\":5,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":20,\"discipline\":\"KART\"}");
        assertEquals("KART", universe.getAsJsonArray("series").get(0).getAsJsonObject().get("discipline").getAsString());
        post("/universe/track", "{\"name\":\"Circuit\",\"country\":\"CAN\",\"type\":\"ROAD\",\"lengthMetres\":5000}");
        universe = post("/universe/track", "{\"name\":\"Kartodromo\",\"country\":\"ITA\",\"type\":\"ROAD\",\"lengthMetres\":1200,\"discipline\":\"KART\"}");
        assertEquals("KART", universe.getAsJsonArray("tracks").get(1).getAsJsonObject().get("discipline").getAsString());
        assertEquals("CAR", universe.getAsJsonArray("tracks").get(0).getAsJsonObject().get("discipline").getAsString());
        assertEquals(400, call("/api/setup/random-teams", "{\"seriesId\":0,\"count\":6}", server.token()).statusCode());   // room for 5
        universe = post("/setup/random-teams", "{\"seriesId\":0,\"count\":3}");
        assertEquals(3, universe.getAsJsonArray("teams").size());
        assertEquals(3, universe.getAsJsonArray("organizations").size());
        assertFalse(universe.get("canAddDrivers").getAsBoolean());   // not before the drivers are generated
        universe = post("/setup/generate-drivers", "{}");
        int drivers = universe.get("drivers").getAsInt();
        assertTrue(universe.get("canAddDrivers").getAsBoolean());
        universe = post("/universe/add-driver", "{\"name\":\"Kimi Test\",\"nationality\":\"FIN\",\"gender\":\"MALE\",\"age\":15}");
        assertEquals("Kimi Test", universe.getAsJsonObject("addedDriver").get("name").getAsString());
        assertEquals(drivers + 1, universe.get("drivers").getAsInt());
        assertEquals(400, call("/api/setup/start", "{\"calendars\":{\"0\":[0]}}", server.token()).statusCode());   // karts don't race at circuits
        JsonObject state = post("/setup/start", "{\"calendars\":{\"0\":[1,1]}}");
        assertEquals("IN_SEASON", state.get("pause").getAsString());
        state = post("/round", "{}");
        assertEquals(1, state.get("completedRounds").getAsInt());
    }

    // At the additions pause a new series can be added; it gets required teams to name
    @Test void additionsInTheOffseason() throws Exception {
        post("/new-quick", "{\"name\":\"Additions\"}");
        post("/finish-season", "{}");
        JsonObject universe = get("/universe").getAsJsonObject();
        assertTrue(universe.get("canAddStructure").getAsBoolean());
        post("/universe/pyramid", "{\"name\":\"Stock Car Tour\",\"prestige\":0.6}");
        universe = post("/universe/series", "{\"name\":\"National Cup\",\"pyramidId\":1,\"tier\":1,\"carsPerTeam\":1,\"minTeams\":3,\"maxTeams\":6,\"scoringSystemId\":0,\"lengthKind\":\"MILES\",\"lengthValue\":643738}");   // 400 miles
        long cup = universe.getAsJsonArray("series").get(3).getAsJsonObject().get("id").getAsLong();
        assertEquals("MILES", universe.getAsJsonArray("series").get(3).getAsJsonObject().get("lengthKind").getAsString());
        JsonObject state = post("/offseason/finish-additions", "{}");
        assertEquals("NEW_TEAMS", state.get("pause").getAsString());
        assertFalse(get("/universe").getAsJsonObject().get("canAddStructure").getAsBoolean());
        int named = 0;
        while(state.get("pause").getAsString().equals("NEW_TEAMS")){
            JsonObject team = get("/offseason/pending-teams").getAsJsonArray().get(0).getAsJsonObject().getAsJsonArray("teams").get(0).getAsJsonObject();
            state = post("/offseason/name-team", "{\"seriesId\":" + team.get("seriesId") + ",\"kind\":\"" + team.get("kind").getAsString()
                + "\",\"name\":\"Stock " + (named++) + "\",\"nationality\":\"USA\",\"organizationName\":\"Stock Org " + named + "\"}");
        }
        assertTrue(named >= 3);
        JsonArray suggested = get("/offseason/suggested-calendars").getAsJsonObject().getAsJsonArray("series");
        JsonObject calendars = new JsonObject();
        JsonObject lengths = new JsonObject();
        for(JsonElement s : suggested){
            calendars.add(s.getAsJsonObject().get("id").getAsString(), s.getAsJsonObject().get("tracks"));
            assertEquals(s.getAsJsonObject().getAsJsonArray("tracks").size(), s.getAsJsonObject().getAsJsonArray("lengths").size());
            for(JsonElement length : s.getAsJsonObject().getAsJsonArray("lengths"))
                assertTrue(length.isJsonNull());   // every race uses its series' length
        }
        JsonArray oval = new JsonArray();
        oval.add(0);
        calendars.add(String.valueOf(cup), oval);
        JsonArray cupLengths = new JsonArray();
        cupLengths.add(JsonParser.parseString("{\"kind\":\"TIME\",\"value\":120}"));   // a two-hour race
        lengths.add(String.valueOf(cup), cupLengths);
        JsonObject request = new JsonObject();
        request.add("calendars", calendars);
        request.add("lengths", lengths);
        state = post("/offseason/calendars", request.toString());
        assertEquals("IN_SEASON", state.get("pause").getAsString());
        assertEquals(2, state.getAsJsonArray("pyramids").size());
    }

    // At the additions pause: renames keep the old name in history, a copied scoring system
    // can switch several series at once, and a series' settings change for next season
    @Test void editingInTheOffseason() throws Exception {
        post("/new-quick", "{\"name\":\"Editing\"}");
        JsonObject state = post("/finish-season", "{}");
        int year = state.get("year").getAsInt();
        JsonObject universe = post("/universe/rename", "{\"kind\":\"team\",\"id\":0,\"name\":\"Works Team\"}");
        assertTrue(universe.get("canRename").getAsBoolean());
        post("/universe/rename", "{\"kind\":\"series\",\"id\":0,\"name\":\"Grand Prix Series\"}");
        assertEquals(400, call("/api/universe/rename", "{\"kind\":\"track\",\"id\":0,\"name\":\"Nope\"}", server.token()).statusCode());

        universe = post("/universe/edit-series", "{\"seriesId\":2,\"carsPerTeam\":2,\"minTeams\":8,\"maxTeams\":14,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":30,\"stages\":3}");
        assertFalse(universe.getAsJsonArray("series").get(2).getAsJsonObject().has("specPercent"));
        universe = post("/universe/edit-series", "{\"seriesId\":2,\"carsPerTeam\":2,\"minTeams\":8,\"maxTeams\":14,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":30,\"stages\":3,\"specPercent\":10}");
        assertEquals(10, universe.getAsJsonArray("series").get(2).getAsJsonObject().get("specPercent").getAsInt());   // a spec series from next season
        assertFalse(universe.getAsJsonArray("series").get(2).getAsJsonObject().get("specLocked").getAsBoolean());
        universe = post("/universe/edit-series", "{\"seriesId\":2,\"carsPerTeam\":2,\"minTeams\":8,\"maxTeams\":14,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":30,\"stages\":3,\"specPercent\":10,\"specLocked\":true}");
        assertTrue(universe.getAsJsonArray("series").get(2).getAsJsonObject().get("specLocked").getAsBoolean());   // 2.1
        JsonObject third = universe.getAsJsonArray("series").get(2).getAsJsonObject();
        assertEquals(3, third.get("stages").getAsInt());
        String playoffs = "\"playoffs\":{\"qualifiers\":8,\"rounds\":[{\"races\":2,\"advancing\":4}],\"finalRaces\":1,\"finalRule\":\"BEST_FINISHER\",\"winPoints\":5,\"stageWinPoints\":1,\"seedBonus\":[5,3,1]}";
        universe = post("/universe/edit-series", "{\"seriesId\":2,\"carsPerTeam\":2,\"minTeams\":8,\"maxTeams\":14,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":30,\"stages\":3," + playoffs + "}");
        assertEquals(8, universe.getAsJsonArray("series").get(2).getAsJsonObject().getAsJsonObject("playoffs").get("qualifiers").getAsInt());
        HttpResponse<String> bad = call("/api/universe/edit-series", "{\"seriesId\":2,\"carsPerTeam\":2,\"minTeams\":8,\"maxTeams\":14,\"scoringSystemId\":0,\"lengthKind\":\"LAPS\",\"lengthValue\":30,"
            + playoffs.replace("\"advancing\":4", "\"advancing\":9") + "}", server.token());
        assertEquals(400, bad.statusCode());
        assertTrue(bad.body().contains("Each round must cut the field"), bad.body());
        assertEquals(14, third.get("maxTeams").getAsInt());
        assertEquals(0, third.get("scoringSystemId").getAsInt());
        assertEquals("LAPS", third.get("lengthKind").getAsString());
        assertEquals(30, third.get("lengthValue").getAsInt());

        JsonObject table = get("/final-table?series=0&year=" + year).getAsJsonObject();
        assertEquals("Premier Series", table.get("series").getAsString());
        boolean oldName = false;
        for(JsonElement t : table.getAsJsonArray("teams"))
            if(t.getAsJsonObject().get("id").getAsLong() == 0)
                oldName = !t.getAsJsonObject().get("name").getAsString().equals("Works Team");
        assertTrue(oldName);
        JsonObject team = get("/team?id=0").getAsJsonObject();
        assertEquals("Works Team", team.get("name").getAsString());
        assertEquals(year, team.getAsJsonArray("formerNames").get(0).getAsJsonObject().get("to").getAsInt());
        boolean announced = false;
        for(JsonElement item : get("/news?year=" + (year + 1)).getAsJsonObject().getAsJsonArray("items"))
            announced |= item.getAsJsonObject().get("headline").getAsString().equals("The Premier Series becomes the Grand Prix Series");
        assertTrue(announced);

        // 1.3.1: scoring waits for the calendars pause, once the new teams are in
        String shortSystem = "{\"name\":\"Short\",\"points\":[10,8,6],\"pole\":0,\"fastestLap\":0,\"fastestLapCutoff\":0,\"stagePoints\":[3,2,1],\"seriesIds\":[1,2]}";
        assertEquals(400, call("/api/universe/scoring", shortSystem, server.token()).statusCode());
        assertEquals(400, call("/api/universe/series-scoring", "{\"seriesId\":1,\"scoringSystemId\":0}", server.token()).statusCode());
        state = post("/offseason/finish-additions", "{}");
        while(state.get("pause").getAsString().equals("NEW_TEAMS")){
            JsonObject planned = get("/offseason/pending-teams").getAsJsonArray().get(0).getAsJsonObject().getAsJsonArray("teams").get(0).getAsJsonObject();
            state = post("/offseason/name-team", "{\"seriesId\":" + planned.get("seriesId") + ",\"kind\":\"" + planned.get("kind").getAsString()
                + "\",\"name\":\"Points " + System.nanoTime() + "\",\"nationality\":\"FRA\",\"organizationName\":\"Points Org " + System.nanoTime() + "\"}");
        }
        assertEquals("CALENDARS", state.get("pause").getAsString());
        universe = post("/universe/scoring", shortSystem);
        assertEquals(3, universe.getAsJsonArray("scoringSystems").get(1).getAsJsonObject().getAsJsonArray("stagePoints").size());
        assertEquals(List.of(0, 1, 1), scoringOf(universe));
        assertEquals(List.of(0, 1, 0), scoringOf(post("/universe/series-scoring", "{\"seriesId\":2,\"scoringSystemId\":0}")));
    }

    private static List<Integer> scoringOf(JsonObject universe){
        List<Integer> systems = new ArrayList<>();
        for(int i = 0; i < 3; i++)
            systems.add(universe.getAsJsonArray("series").get(i).getAsJsonObject().get("scoringSystemId").getAsInt());
        return systems;
    }

    // In a shared-car series the summary's runner-up is the next car, not the winner's crewmate
    @Test void sharedCarMarginsAreToTheNextCar() throws Exception {
        post("/new-quick", "{\"name\":\"Shared\"}");
        post("/finish-season", "{}");
        JsonObject series = get("/universe").getAsJsonObject().getAsJsonArray("series").get(0).getAsJsonObject();
        JsonObject edit = new JsonObject();
        edit.addProperty("seriesId", series.get("id").getAsLong());
        for(String key : new String[]{"carsPerTeam", "minTeams", "maxTeams", "scoringSystemId", "lengthKind", "lengthValue", "stages"})
            edit.add(key, series.get(key));
        edit.addProperty("driversPerCar", 2);
        post("/universe/edit-series", edit.toString());
        JsonObject state = post("/offseason/finish-additions", "{}");
        while(state.get("pause").getAsString().equals("NEW_TEAMS")){
            JsonObject team = get("/offseason/pending-teams").getAsJsonArray().get(0).getAsJsonObject().getAsJsonArray("teams").get(0).getAsJsonObject();
            state = post("/offseason/name-team", "{\"seriesId\":" + team.get("seriesId") + ",\"kind\":\"" + team.get("kind").getAsString()
                + "\",\"name\":\"Crew " + System.nanoTime() + "\",\"nationality\":\"FRA\",\"organizationName\":\"Crew Org " + System.nanoTime() + "\"}");
        }
        JsonObject calendars = new JsonObject();
        int firstSeasonRaces = 0;
        for(JsonElement s : get("/offseason/suggested-calendars").getAsJsonObject().getAsJsonArray("series")){
            calendars.add(s.getAsJsonObject().get("id").getAsString(), s.getAsJsonObject().get("tracks"));
            if(s.getAsJsonObject().get("id").getAsLong() == series.get("id").getAsLong())
                firstSeasonRaces = s.getAsJsonObject().getAsJsonArray("tracks").size();
        }
        JsonObject request = new JsonObject();
        request.add("calendars", calendars);
        assertEquals("IN_SEASON", post("/offseason/calendars", request.toString()).get("pause").getAsString());
        for(int round = 1; round <= 3; round++){
            post("/round", "{}");
            JsonObject results = get("/results?series=" + series.get("id").getAsLong() + "&round=" + round).getAsJsonObject();
            JsonObject summary = results.getAsJsonObject("summary");
            int cars = results.getAsJsonArray("entries").size();   // one row per car
            if(summary.has("marginMillis"))
                assertTrue(summary.get("marginMillis").getAsLong() > 0, "round " + round + " margin " + summary.get("marginMillis"));
            assertTrue(summary.get("leadLap").getAsInt() <= cars, "lead lap counts cars");
        }
        // A shared car's win counts once for its team in the record book
        int teamWins = 0;
        for(JsonElement row : get("/records?series=" + series.get("id").getAsLong()).getAsJsonObject().getAsJsonArray("teams").get(1).getAsJsonObject().getAsJsonArray("rows"))
            teamWins += row.getAsJsonObject().get("value").getAsInt();
        assertTrue(teamWins <= firstSeasonRaces + 3, "team wins " + teamWins + " from " + (firstSeasonRaces + 3) + " races");
    }

    // A class added at the additions pause: its teams are named, its calendar follows its
    // series, and its race results come with the overall order
    @Test void aClassThroughTheServer() throws Exception {
        post("/new-quick", "{\"name\":\"Classes\"}");
        post("/finish-season", "{}");
        JsonObject universe = post("/universe/class", "{\"hostSeriesId\":0,\"hostClassName\":\"Pro\",\"className\":\"Am\",\"carsPerTeam\":2,\"minTeams\":8,\"maxTeams\":12,\"paceOffsetPercent\":5}");
        JsonObject am = universe.getAsJsonArray("series").get(3).getAsJsonObject();
        assertEquals(0, am.get("hostSeriesId").getAsInt());
        assertEquals("Am", am.get("className").getAsString());
        long amId = am.get("id").getAsLong();
        JsonObject state = post("/offseason/finish-additions", "{}");
        int named = 0;
        while(state.get("pause").getAsString().equals("NEW_TEAMS")){
            JsonObject team = get("/offseason/pending-teams").getAsJsonArray().get(0).getAsJsonObject().getAsJsonArray("teams").get(0).getAsJsonObject();
            state = post("/offseason/name-team", "{\"seriesId\":" + team.get("seriesId") + ",\"kind\":\"" + team.get("kind").getAsString()
                + "\",\"name\":\"Am Team " + (named++) + "\",\"nationality\":\"USA\",\"organizationName\":\"Am Org " + named + "\"}");
        }
        assertTrue(named >= 8);
        JsonObject calendars = new JsonObject();
        for(JsonElement s : get("/offseason/suggested-calendars").getAsJsonObject().getAsJsonArray("series"))
            if(s.getAsJsonObject().get("id").getAsLong() != amId && s.getAsJsonObject().getAsJsonArray("tracks").size() > 0)
                calendars.add(s.getAsJsonObject().get("id").getAsString(), s.getAsJsonObject().get("tracks"));
        JsonObject request = new JsonObject();
        request.add("calendars", calendars);
        state = post("/offseason/calendars", request.toString());
        assertEquals("IN_SEASON", state.get("pause").getAsString());
        post("/round", "{}");
        JsonObject results = get("/results?series=" + amId + "&round=1").getAsJsonObject();
        JsonArray overall = results.getAsJsonArray("overall");
        assertEquals("Pro", overall.get(0).getAsJsonObject().get("className").getAsString());
        assertEquals("Am", overall.get(overall.size() - 1).getAsJsonObject().get("className").getAsString());
    }

    @Test void browsingPages() throws Exception {
        post("/new-quick", "{\"name\":\"Browse\"}");
        post("/round", "{}");
        JsonArray drivers = get("/drivers?filter=racing").getAsJsonArray();
        assertEquals(60, drivers.size());
        long driverId = drivers.get(0).getAsJsonObject().get("id").getAsLong();
        String code = drivers.get(0).getAsJsonObject().get("code").getAsString();
        assertTrue(get("/drivers?q=" + code).getAsJsonArray().size() >= 1);
        assertTrue(get("/drivers?filter=free").getAsJsonArray().size() > 0);
        JsonObject driver = get("/driver?id=" + driverId).getAsJsonObject();
        assertFalse(driver.has("rating"));   // ratings stay hidden
        assertFalse(driver.getAsJsonArray("contracts").isEmpty());
        assertTrue(driver.getAsJsonObject("stats").get("starts").getAsInt() <= 1);

        JsonArray teams = get("/teams").getAsJsonArray();
        assertEquals(30, teams.size());
        JsonObject team = get("/team?id=0").getAsJsonObject();
        assertEquals(2, team.getAsJsonArray("drivers").size());
        assertFalse(team.has("rating"));
        long orgId = team.getAsJsonObject("organization").get("id").getAsLong();
        assertEquals(0, get("/organization?id=" + orgId).getAsJsonObject().getAsJsonArray("finances").size());

        post("/finish-season", "{}");
        JsonObject org = get("/organization?id=" + orgId).getAsJsonObject();
        assertEquals(1, org.getAsJsonArray("finances").size());   // settled in step 1
        assertTrue(get("/organizations").getAsJsonArray().size() >= 20);
        JsonArray history = get("/history").getAsJsonArray();
        assertEquals(1, history.size());
        assertEquals(3, history.get(0).getAsJsonObject().getAsJsonArray("champions").size());
        int year = history.get(0).getAsJsonObject().get("year").getAsInt();
        JsonObject table = get("/final-table?series=0&year=" + year).getAsJsonObject();
        assertEquals(10, table.getAsJsonArray("teams").size());

        // Round summary and records
        JsonObject summary = get("/results?series=0&round=1").getAsJsonObject().getAsJsonObject("summary");
        assertTrue(summary.has("winner") && summary.has("pole"));   // no fastest lap when its holder finished outside the cutoff
        assertTrue(summary.get("firstWin").getAsBoolean());   // the first race of a new universe
        JsonObject records = get("/records").getAsJsonObject();
        JsonObject titles = records.getAsJsonArray("drivers").get(0).getAsJsonObject();
        assertEquals("Titles", titles.get("label").getAsString());
        assertFalse(titles.getAsJsonArray("rows").isEmpty());
        assertFalse(records.getAsJsonArray("singles").isEmpty());
        // News: first wins in a new universe's first races, and the champions once the season closes
        JsonObject news = get("/news?year=" + year).getAsJsonObject();
        boolean firstWin = false, champions = false;
        for(JsonElement item : news.getAsJsonArray("items")){
            JsonObject o = item.getAsJsonObject();
            firstWin |= o.get("headline").getAsString().contains("first career win");
            champions |= o.get("section").getAsString().equals("champions");
        }
        assertTrue(firstWin && champions);
        JsonObject preseason = get("/news").getAsJsonObject();   // the next season, during its offseason
        assertEquals(year + 1, preseason.get("year").getAsInt());
        for(JsonElement item : preseason.getAsJsonArray("items"))
            assertEquals("preseason", item.getAsJsonObject().get("section").getAsString());

        JsonObject progression = get("/points-progression?series=0&year=" + year).getAsJsonObject();
        assertEquals(14, progression.getAsJsonArray("races").size());
        assertEquals(5, progression.getAsJsonArray("lines").size());
        assertTrue(get("/driver?id=" + driverId).getAsJsonObject().has("headToHeads"));

        JsonObject fame = get("/hall-of-fame").getAsJsonObject();
        assertEquals(50, fame.get("threshold").getAsInt());
        for(JsonElement inductee : fame.getAsJsonArray("inductees"))
            assertTrue(inductee.getAsJsonObject().get("points").getAsDouble() >= 50);
        assertTrue(get("/driver?id=" + driverId).getAsJsonObject().has("hallOfFamePoints"));
        JsonObject premier = get("/records?series=0").getAsJsonObject();
        assertEquals(1, premier.getAsJsonArray("drivers").get(0).getAsJsonObject().getAsJsonArray("rows").get(0).getAsJsonObject().get("value").getAsInt());
        assertTrue(table.getAsJsonArray("drivers").size() >= 20);
        assertTrue(call("/api/driver?id=99999", null, server.token()).statusCode() >= 400);
    }

    @Test void errorsComeBackAsMessages() throws Exception {
        HttpResponse<String> response = call("/api/new-quick", "{\"name\":\"../escape\"}", server.token());
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("Save names use letters"));
        post("/new-quick", "{\"name\":\"Taken\"}");
        response = call("/api/new-quick", "{\"name\":\"Taken\"}", server.token());
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("already exists"));
    }

    // A save that can't be read reports why, instead of dropping the connection
    @Test void unreadableSavesSayWhy() throws Exception {
        java.nio.file.Files.write(dir.resolve("Broken.rollingstart"), new byte[]{1, 2, 3});
        HttpResponse<String> response = call("/api/load", "{\"name\":\"Broken\"}", server.token());
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("hash file"), response.body());
    }

    @Test void saveAsMakesACopyAndPlaysOnIt() throws Exception {
        post("/new-quick", "{\"name\":\"Original\"}");
        post("/round", "{}");
        JsonObject state = post("/save-as", "{\"name\":\"Copy\"}");
        assertEquals("Copy", state.get("saveName").getAsString());
        post("/round", "{}");
        assertEquals(2, post("/load", "{\"name\":\"Copy\"}").get("completedRounds").getAsInt());
        assertEquals(1, post("/load", "{\"name\":\"Original\"}").get("completedRounds").getAsInt());
        assertEquals(400, call("/api/save-as", "{\"name\":\"Copy\"}", server.token()).statusCode());
    }

    @Test void deletingASave() throws Exception {
        post("/new-quick", "{\"name\":\"Doomed\"}");
        assertEquals(400, call("/api/delete-save", "{\"name\":\"Doomed\"}", server.token()).statusCode());   // still open
        post("/close", "{}");
        JsonArray left = postForArray("/delete-save", "{\"name\":\"Doomed\"}");
        assertEquals(0, left.size());
        assertFalse(java.nio.file.Files.exists(dir.resolve("Doomed.rollingstart.sha256")));
        assertEquals(400, call("/api/delete-save", "{\"name\":\"Doomed\"}", server.token()).statusCode());   // already gone
        assertEquals(400, call("/api/delete-save", "{\"name\":\"../pom\"}", server.token()).statusCode());   // not a save name
    }

    private JsonArray postForArray(String path, String body) throws Exception {
        HttpResponse<String> response = call("/api" + path, body, server.token());
        assertEquals(200, response.statusCode(), response.body());
        return JsonParser.parseString(response.body()).getAsJsonArray();
    }

    // Saves from before the game was named are copied into the new folder once; the originals stay
    @Test void oldSavesAreCopiedAcross() throws Exception {
        Path legacy = dir.resolve("legacy");
        Path fresh = dir.resolve("fresh");
        new SaveManager(legacy).save(io.rollingstart.engine.QuickStart.create(io.rollingstart.Rules.defaults(), 2026,
            new io.rollingstart.RandomDiceRoller(new java.util.Random(1)), new io.rollingstart.engine.NameGenerator()), "Old career");
        java.nio.file.Files.move(legacy.resolve("Old career.rollingstart"), legacy.resolve("Old career.racingsim"));
        java.nio.file.Files.move(legacy.resolve("Old career.rollingstart.sha256"), legacy.resolve("Old career.racingsim.sha256"));
        SaveManager saves = new SaveManager(fresh);
        assertEquals(1, saves.adoptLegacySaves(legacy));
        assertEquals("Old career", saves.list().get(0).name());
        assertTrue(saves.load("Old career").phase() == io.rollingstart.World.Phase.IN_SEASON);
        assertTrue(java.nio.file.Files.exists(legacy.resolve("Old career.racingsim")));   // left in place
        assertEquals(0, saves.adoptLegacySaves(legacy));   // only once
    }

    @Test void backToTheMainMenu() throws Exception {
        post("/new-quick", "{\"name\":\"Menu\"}");
        post("/round", "{}");
        JsonObject state = post("/close", "{}");
        assertFalse(state.get("open").getAsBoolean());
        state = post("/load", "{\"name\":\"Menu\"}");
        assertEquals(1, state.get("completedRounds").getAsInt());
    }

    @Test void quitStopsTheServer() throws Exception {
        post("/quit", "{}");
        assertTrue(quit.await(5, TimeUnit.SECONDS));
    }

    // 1.4: layouts are added, joined and separated at the additions pause, and a track's page
    // covers all of them
    @Test void trackLayoutsAndPages() throws Exception {
        post("/new-quick", "{\"name\":\"Layouts\"}");
        post("/finish-season", "{}");
        JsonArray list = get("/track-list").getAsJsonArray();
        JsonObject raced = null;
        for(JsonElement t : list)
            if(raced == null && t.getAsJsonObject().get("races").getAsInt() > 0)
                raced = t.getAsJsonObject();
        long id = raced.get("id").getAsLong();
        int tracks = list.size(), races = raced.get("races").getAsInt();

        post("/universe/track", "{\"name\":\"Other\",\"country\":\"" + raced.get("country").getAsString() + "\",\"type\":\"OVAL\",\"lengthMetres\":2000,\"discipline\":\"CAR\"}");
        JsonObject universe = post("/universe/layout", "{\"trackId\":" + id + ",\"layoutName\":\"Short\",\"type\":\"ROAD\",\"lengthMetres\":2000,\"discipline\":\"CAR\"}");
        JsonObject layout = null, other = null;
        for(JsonElement t : universe.getAsJsonArray("tracks")){
            if(t.getAsJsonObject().get("ownName").getAsString().equals("Other"))
                other = t.getAsJsonObject();
            if(t.getAsJsonObject().has("mainTrackId"))
                layout = t.getAsJsonObject();
        }
        assertEquals(raced.get("name").getAsString() + " (Short)", layout.get("name").getAsString());
        assertEquals(id, layout.get("mainTrackId").getAsLong());

        // The raced track joins the other, taking its races along
        assertEquals(400, call("/api/universe/join-track", "{\"trackId\":" + id + ",\"mainTrackId\":" + other.get("id") + ",\"layoutName\":\"Road\"}", server.token()).statusCode());   // has a layout itself
        post("/universe/separate-layout", "{\"trackId\":" + layout.get("id") + "}");
        post("/universe/join-track", "{\"trackId\":" + id + ",\"mainTrackId\":" + other.get("id") + ",\"layoutName\":\"Road\"}");
        assertEquals(tracks + 2 - 1, get("/track-list").getAsJsonArray().size());
        JsonObject page = get("/track?id=" + id).getAsJsonObject();
        assertEquals("Other", page.get("name").getAsString());
        assertEquals(id, page.get("picked").getAsLong());
        assertEquals(races, page.get("races").getAsInt());
        JsonArray layouts = page.getAsJsonArray("layouts");
        assertEquals(2, layouts.size());
        assertEquals(0, layouts.get(0).getAsJsonObject().get("races").getAsInt());
        assertEquals(races, layouts.get(1).getAsJsonObject().get("races").getAsInt());
        assertEquals("Road", layouts.get(1).getAsJsonObject().get("name").getAsString());
        assertEquals(page.getAsJsonArray("drivers"), layouts.get(1).getAsJsonObject().getAsJsonArray("drivers"));
        int wins = 0;
        for(JsonElement t : page.getAsJsonArray("teams"))
            wins += t.getAsJsonObject().get("wins").getAsInt();
        assertEquals(page.getAsJsonArray("results").size(), wins);
        assertTrue(page.getAsJsonArray("results").get(0).getAsJsonObject().has("winners"));

        post("/universe/edit-track", "{\"trackId\":" + id + ",\"layoutName\":\"Grand Prix\"}");
        assertEquals("Grand Prix", get("/track?id=" + id).getAsJsonObject().getAsJsonArray("layouts").get(1).getAsJsonObject().get("name").getAsString());
        assertTrue(call("/api/track?id=999", null, server.token()).statusCode() >= 400);
    }
}
