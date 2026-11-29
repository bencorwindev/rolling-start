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
// Format 3 saves kept one race length per pyramid; each series now has its own,
// starting from its pyramid's, so races run exactly as before. Nothing had been
// renamed, so there are no earlier names.
// Format 4 saves had no per-race lengths, and their race rules no DNF distance
// scaling values (filled in from the defaults, so every save gets the scaling).
final class SaveUpgrades {
    private SaveUpgrades(){}

    static void upgrade(JsonObject root, Gson gson){
        int version = root.get("format").getAsInt();
        if(version < 2)
            fromOne(root, gson);
        if(version < 3)
            fromTwo(root);
        if(version < 4)
            fromThree(root);
        if(version < 5)
            fromFour(root, gson);
        if(version < 6)
            fromFive(root, gson);
        if(version < 7)
            fromSix(root, gson);
        if(version < 8)
            fromSeven(root);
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

    private static void fromThree(JsonObject root){
        java.util.Map<Long, JsonObject> pyramids = new java.util.HashMap<>();
        for(JsonElement p : array(root, "pyramids")){
            JsonObject pyramid = p.getAsJsonObject();
            pyramids.put(pyramid.get("id").getAsLong(), pyramid);
        }
        for(JsonElement s : array(root, "series")){
            JsonObject series = s.getAsJsonObject();
            JsonObject pyramid = pyramids.get(series.get("pyramidId").getAsLong());
            if(pyramid != null && pyramid.has("raceLengthKind")){
                series.add("raceLengthKind", pyramid.get("raceLengthKind").deepCopy());
                series.add("raceLengthValue", pyramid.get("raceLengthValue").deepCopy());
            }
        }
        for(JsonObject pyramid : pyramids.values()){
            pyramid.remove("raceLengthKind");
            pyramid.remove("raceLengthValue");
        }
        for(String key : new String[]{"pyramids", "series", "teams", "organizations"})
            for(JsonElement e : array(root, key))
                if(!e.getAsJsonObject().has("earlierNames"))
                    e.getAsJsonObject().add("earlierNames", new JsonArray());
    }

    // Format 4 saves predate per-race lengths (none; null reads as none) and the DNF
    // distance scaling, whose rule values come from today's defaults
    private static void fromFour(JsonObject root, Gson gson){
        JsonElement rules = root.get("rules");
        if(rules != null && rules.isJsonObject())
            fillMissing(rules.getAsJsonObject(), gson.toJsonTree(Rules.defaults()).getAsJsonObject());
    }

    // 1.1 changes the market and academy numbers for every save (Ben): bigger academy
    // bonuses, organization loyalty, more academy places. A value someone changed from
    // the old default is left alone.
    private static void fromFive(JsonObject root, Gson gson){
        JsonObject rules = root.getAsJsonObject("rules");
        if(rules == null)
            return;
        fillMissing(rules, gson.toJsonTree(Rules.defaults()).getAsJsonObject());
        JsonObject market = rules.getAsJsonObject("market");
        replaceIf(market, "academyBonus", 0.15, 0.25);
        replaceIf(market, "academyLoyalty", 0.3, 0.4);
        JsonObject academy = rules.getAsJsonObject("academy");
        JsonArray oldOffers = new JsonArray();
        for(int n : new int[]{3, 3, 2, 2, 1, 1, 0, 0})
            oldOffers.add(n);
        if(academy != null && oldOffers.equals(academy.get("offersByStyle")))
            academy.add("offersByStyle", gson.toJsonTree(Rules.defaults().academy().offersByStyle()));
    }

    // 1.2: weekends (none stored: a series races on weekends 1, 2, 3... as before), no
    // races open to guests, and the guest rule values from today's defaults
    private static void fromSix(JsonObject root, Gson gson){
        JsonObject rules = root.getAsJsonObject("rules");
        if(rules != null)
            fillMissing(rules, gson.toJsonTree(Rules.defaults()).getAsJsonObject());
    }

    // 1.2: expansion rolls for each open place (10%, up to two a series) instead of once a
    // series (20%, one); saves still on the old defaults move to the new ones
    private static void fromSeven(JsonObject root){
        JsonObject rules = root.getAsJsonObject("rules");
        JsonObject universe = rules == null ? null : rules.getAsJsonObject("universe");
        if(universe == null || !universe.has("expansionChance") || !universe.has("maxExpansionsPerSeries"))
            return;
        if(Math.abs(universe.get("expansionChance").getAsDouble() - 0.2) < 1e-9 && universe.get("maxExpansionsPerSeries").getAsInt() == 1){
            universe.addProperty("expansionChance", 0.1);
            universe.addProperty("maxExpansionsPerSeries", 2);
        }
    }

    private static void replaceIf(JsonObject group, String key, double old, double now){
        if(group != null && group.has(key) && Math.abs(group.get(key).getAsDouble() - old) < 1e-9)
            group.addProperty(key, now);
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
