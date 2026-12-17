package io.rollingstart;

import com.google.gson.Gson;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

// 1.3.1 (save format 14): each race entry is saved as a row of its values in a fixed order
// instead of an object repeating every field name. Race results were 90% of a long career's
// save, and the field names most of that. Rows read back exactly what was written (doubles
// keep every digit; null stays null, an empty list stays empty). Entries saved as objects
// (format 13 and earlier) still read. A field added later goes on the end of the row, so
// older rows, being shorter, read it as null (or 0 / false).
final class RaceEntryRows implements TypeAdapterFactory {
    // The row's order; never reorder, only append
    static final List<String> COLUMNS = List.of("driverId", "teamId", "driverRating", "driverTrackAdjustment", "teamRating", "teamTrackAdjustment",
        "qualifyingRoll", "qualifyingScore", "gridPosition", "raceRoll", "gridBonusPercent", "raceScore", "lapsCompleted", "raceTimeMillis", "status",
        "position", "points", "pole", "fastestLap", "stageRolls", "stagePositions", "stagePoints", "car", "stints", "restartRolls", "lapsLed");

    @Override
    @SuppressWarnings("unchecked")
    public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type){
        if(type.getRawType() != WorldSave.RaceEntrySave.class)
            return null;
        TypeAdapter<WorldSave.RaceEntrySave> asObject = gson.getDelegateAdapter(this, TypeToken.get(WorldSave.RaceEntrySave.class));
        return (TypeAdapter<T>) new TypeAdapter<WorldSave.RaceEntrySave>(){
            @Override
            public void write(JsonWriter out, WorldSave.RaceEntrySave e) throws IOException {
                if(e == null){
                    out.nullValue();
                    return;
                }
                out.beginArray();
                out.value(e.driverId());
                out.value(e.teamId());
                out.value(e.driverRating());
                out.value(e.driverTrackAdjustment());
                out.value(e.teamRating());
                out.value(e.teamTrackAdjustment());
                out.value(e.qualifyingRoll());
                out.value(e.qualifyingScore());
                out.value(e.gridPosition());
                out.value(e.raceRoll());
                out.value(e.gridBonusPercent());
                out.value(e.raceScore());
                out.value(e.lapsCompleted());
                out.value(e.raceTimeMillis());
                out.value(e.status() == null ? null : e.status().name());
                out.value(e.position());
                out.value(e.points());
                out.value(e.pole() ? 1 : 0);
                out.value(e.fastestLap() ? 1 : 0);
                ints(out, e.stageRolls());
                ints(out, e.stagePositions());
                out.value(e.stagePoints());
                out.value(e.car());
                if(e.stints() != null || e.restartRolls() != null || e.lapsLed() != null)   // races without pit stops, restarts or laps led end at the car
                    ints(out, e.stints());
                if(e.restartRolls() != null || e.lapsLed() != null)
                    ints(out, e.restartRolls());
                if(e.lapsLed() != null)
                    out.value(e.lapsLed());
                out.endArray();
            }

            @Override
            public WorldSave.RaceEntrySave read(JsonReader in) throws IOException {
                if(in.peek() == JsonToken.NULL){
                    in.nextNull();
                    return null;
                }
                if(in.peek() == JsonToken.BEGIN_OBJECT)
                    return asObject.read(in);   // format 13 and earlier
                in.beginArray();
                Row r = new Row(in);
                WorldSave.RaceEntrySave e = new WorldSave.RaceEntrySave(r.longValue(), r.longValue(), r.doubleValue(), r.doubleValue(), r.doubleValue(), r.doubleValue(),
                    r.intValue(), r.doubleValue(), r.boxedInt(), r.boxedInt(), r.boxedDouble(), r.boxedDouble(),
                    r.boxedInt(), r.boxedLong(), r.status(), r.boxedInt(), r.intValue(), r.flag(), r.flag(),
                    r.ints(), r.ints(), r.intValue(), r.intValue(), r.ints(), r.ints(), r.boxedInt());
                while(in.hasNext())
                    in.skipValue();   // columns from a newer game would be refused earlier, by the format number
                in.endArray();
                return e;
            }
        };
    }

    private static void ints(JsonWriter out, List<Integer> values) throws IOException {
        if(values == null){
            out.nullValue();
            return;
        }
        out.beginArray();
        for(Integer v : values)
            out.value(v);
        out.endArray();
    }

    // Reads a row's values in order; a missing value at the end of a short row is null (or 0 / false)
    private static final class Row {
        private final JsonReader in;

        Row(JsonReader in){
            this.in = in;
        }

        private boolean missing() throws IOException {
            if(!in.hasNext())
                return true;
            if(in.peek() == JsonToken.NULL){
                in.nextNull();
                return true;
            }
            return false;
        }

        long longValue() throws IOException { return missing() ? 0 : in.nextLong(); }
        int intValue() throws IOException { return missing() ? 0 : in.nextInt(); }
        double doubleValue() throws IOException { return missing() ? 0 : in.nextDouble(); }
        Integer boxedInt() throws IOException { return missing() ? null : in.nextInt(); }
        Long boxedLong() throws IOException { return missing() ? null : in.nextLong(); }
        Double boxedDouble() throws IOException { return missing() ? null : in.nextDouble(); }
        boolean flag() throws IOException {
            if(missing())
                return false;
            return in.peek() == JsonToken.BOOLEAN ? in.nextBoolean() : in.nextInt() != 0;
        }
        FinishStatus status() throws IOException { return missing() ? null : FinishStatus.valueOf(in.nextString()); }
        List<Integer> ints() throws IOException {
            if(missing())
                return null;
            List<Integer> values = new ArrayList<>();
            in.beginArray();
            while(in.hasNext()){
                if(in.peek() == JsonToken.NULL){
                    in.nextNull();
                    values.add(null);
                }
                else
                    values.add(in.nextInt());
            }
            in.endArray();
            return values;
        }
    }
}
