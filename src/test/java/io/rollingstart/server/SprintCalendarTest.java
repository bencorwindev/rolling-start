package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

// 2.1: the calendar editor shows a sprint with its race; the game gets it as a race of its own just before
public class SprintCalendarTest {
    @Test void aSprintBecomesARaceJustBeforeItsRace(){
        JsonObject body = JsonParser.parseString("""
            { "calendars": { "0": [5, 6] }, "weekends": { "0": [3, 4] }, "lengths": { "0": [null, { "kind": "TIME", "value": 360 }] },
              "guests": { "0": [false, true] }, "names": { "0": ["Opener", null] },
              "sprints": { "0": [{ "reversed": 10, "scoring": 2, "length": { "kind": "LAPS", "value": 20 } }, null] },
              "scoring": { "0": [null, 3] } }""").getAsJsonObject();
        JsonObject out = GameServer.withSprints(body);
        assertEquals(JsonParser.parseString("{ \"0\": [5, 5, 6] }"), out.get("calendars"));
        assertEquals(JsonParser.parseString("{ \"0\": [3, 3, 4] }"), out.get("weekends"));
        assertEquals(JsonParser.parseString("{ \"0\": [{ \"kind\": \"LAPS\", \"value\": 20 }, null, { \"kind\": \"TIME\", \"value\": 360 }] }"), out.get("lengths"));
        assertEquals(JsonParser.parseString("{ \"0\": [false, false, true] }"), out.get("guests"));
        assertEquals(JsonParser.parseString("{ \"0\": [null, \"Opener\", null] }"), out.get("names"));
        assertEquals(JsonParser.parseString("{ \"0\": [{ \"sprint\": true, \"reversed\": 10, \"scoring\": 2 }, null, { \"scoring\": 3 }] }"), out.get("formats"));
    }

    @Test void withoutSprintsNothingMoves(){
        JsonObject body = JsonParser.parseString("{ \"calendars\": { \"1\": [2, 3] }, \"weekends\": { \"1\": [1, 2] } }").getAsJsonObject();
        JsonObject out = GameServer.withSprints(body);
        assertEquals(body.get("calendars"), out.get("calendars"));
        assertEquals(body.get("weekends"), out.get("weekends"));
        assertEquals(JsonParser.parseString("{ \"1\": [null, null] }"), out.get("formats"));
    }
}
