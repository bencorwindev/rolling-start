package io.rollingstart;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashSet;
import java.util.Set;

// Brings older saves up to the current format before they're restored.
//
// Format 1 saves may predate: rule groups or rule values added later (filled in
// with today's defaults), driver codes and series and pyramid abbreviations
// (generated as they would be today) and car numbers (none; a season in progress
// numbers its cars when loaded). The new-team plan simply starts unplanned.
// Format 2 saves stored a subsidized contract's salary without the subsidy.
final class SaveUpgrades {
    private SaveUpgrades(){}

    static void upgrade(JsonObject root, Gson gson){
        int version = root.get("format").getAsInt();
        if(version < 2)
            fromOne(root, gson);
        if(version < 3)
            fromTwo(root);
        root.addProperty("format", WorldSave.FORMAT);
    }

    private static void fromOne(JsonObject root, Gson gson){
        JsonObject defaults = gson.toJsonTree(Rules.defaults()).getAsJsonObject();
        JsonElement rules = root.get("rules");
        if(rules == null || !rules.isJsonObject())
            root.add("rules", defaults);
        else
            fillMissing(rules.getAsJsonObject(), defaults);

        Set<String> taken = new HashSet<>();
        for(JsonElement p : array(root, "pyramids")){
            JsonObject pyramid = p.getAsJsonObject();
            if(!pyramid.has("abbreviation") || pyramid.get("abbreviation").isJsonNull())
                pyramid.addProperty("abbreviation", Labels.abbreviation(pyramid.get("name").getAsString(), taken));
            taken.add(pyramid.get("abbreviation").getAsString());
        }
        taken.clear();
        for(JsonElement s : array(root, "series")){
            JsonObject series = s.getAsJsonObject();
            if(!series.has("abbreviation") || series.get("abbreviation").isJsonNull())
                series.addProperty("abbreviation", Labels.abbreviation(series.get("name").getAsString(), taken));
            taken.add(series.get("abbreviation").getAsString());
        }
        taken.clear();
        for(JsonElement d : array(root, "drivers")){
            JsonObject driver = d.getAsJsonObject();
            boolean retired = driver.has("retiredSeason") && !driver.get("retiredSeason").isJsonNull();
            if(!driver.has("code") || driver.get("code").isJsonNull())
                driver.addProperty("code", Labels.driverCode(driver.get("name").getAsString(), retired ? new HashSet<>() : taken));
            if(!retired)
                taken.add(driver.get("code").getAsString());
        }
        if(!root.has("carNumbers") || root.get("carNumbers").isJsonNull())
            root.add("carNumbers", new JsonArray());
    }

    // Before format 3, a subsidized contract's salary was only the team's share, with the
    // academy's subsidy on top; now the salary is the full pay, so the subsidy is added in
    private static void fromTwo(JsonObject root){
        for(JsonElement c : array(root, "seatContracts")){
            JsonObject contract = c.getAsJsonObject();
            JsonElement amounts = contract.get("subsidyAmounts");
            if(amounts == null || amounts.isJsonNull())
                continue;
            JsonArray salaries = contract.getAsJsonArray("salaries");
            JsonArray paid = new JsonArray();
            for(int i = 0; i < salaries.size(); i++)
                paid.add(salaries.get(i).getAsLong() + amounts.getAsJsonArray().get(i).getAsLong());
            contract.add("salaries", paid);
        }
    }

    // Adds every value the defaults have and the save doesn't, at any depth
    private static void fillMissing(JsonObject target, JsonObject defaults){
        for(String key : defaults.keySet()){
            JsonElement value = defaults.get(key);
            if(!target.has(key) || target.get(key).isJsonNull())
                target.add(key, value.deepCopy());
            else if(value.isJsonObject() && target.get(key).isJsonObject())
                fillMissing(target.getAsJsonObject(key), value.getAsJsonObject());
        }
    }

    private static JsonArray array(JsonObject root, String key){
        JsonElement value = root.get(key);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }
}
