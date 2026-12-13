package io.rollingstart.server;

import io.rollingstart.CareerStats;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.World;
import io.rollingstart.engine.RookieClasses;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 1.4: the rookie class list and each class's page (see RookieClasses)
final class RookieViews {
    private RookieViews(){}

    // Every class, newest first
    static Map<String, Object> classes(World world){
        RookieClasses facts = new RookieClasses(world);
        List<Map<String, Object>> rows = new ArrayList<>();
        for(int year : facts.years())
            rows.add(0, summary(world, facts, year));
        return Map.of("counted", RookieClasses.COUNTED, "classes", rows);
    }

    private static Map<String, Object> summary(World world, RookieClasses facts, int year){
        List<Driver> drivers = facts.best(year);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("year", year);
        row.put("startingField", facts.isStartingField(year));
        row.put("drivers", drivers.size());
        row.put("active", drivers.stream().filter(d -> d.getStatus() != DriverStatus.RETIRED).count());
        row.put("score", facts.score(year));   // null for the starting field
        row.put("rank", facts.rank(year));
        row.put("ranked", facts.ranked());
        row.put("sameAge", facts.sameAge(year));
        row.put("best", facts.best(year).stream().limit(3).filter(d -> facts.pointsOf(d.getId(), Integer.MAX_VALUE) > 0).map(d -> BrowseViews.driverLink(world, d.getId())).toList());
        return row;
    }

    static Map<String, Object> rookieClass(World world, int year){
        RookieClasses facts = new RookieClasses(world);
        if(!facts.years().contains(year))
            throw new IllegalArgumentException("No drivers arrived in " + year);
        Map<String, Object> view = summary(world, facts, year);
        view.put("counted", RookieClasses.COUNTED);
        view.put("previous", facts.years().stream().filter(y -> y < year).reduce((a, b) -> b).orElse(null));
        view.put("next", facts.years().stream().filter(y -> y > year).findFirst().orElse(null));
        double threshold = world.getRules().hallOfFame().threshold();
        List<Map<String, Object>> rows = new ArrayList<>();
        int raced = 0, topTier = 0, winners = 0, champions = 0, inducted = 0;
        for(Driver d : facts.best(year)){
            CareerStats s = facts.stats(d.getId());
            double points = facts.pointsOf(d.getId(), Integer.MAX_VALUE);
            boolean retired = d.getStatus() == DriverStatus.RETIRED;
            boolean fame = retired && Math.round(points * 100.0) / 100.0 >= threshold;
            boolean top = facts.racedTopTier(d.getId());
            if(s.starts() > 0)
                raced++;
            if(top)
                topTier++;
            if(s.wins() > 0)
                winners++;
            if(s.championships() > 0)
                champions++;
            if(fame)
                inducted++;
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.driverLink(world, d.getId()));
            row.put("debutAge", d.ageAtThisTime(year));
            row.put("retired", retired ? d.getRetiredSeason() : null);
            row.put("topTier", top);
            row.put("starts", s.starts());
            row.put("wins", s.wins());
            row.put("podiums", s.podiums());
            row.put("titles", s.championships());
            row.put("points", RookieClasses.tenths(points));
            row.put("inducted", fame);
            rows.add(row);
        }
        view.put("raced", raced);
        view.put("topTier", topTier);
        view.put("winners", winners);
        view.put("champions", champions);
        view.put("inducted", inducted);
        view.put("roster", rows);
        return view;
    }
}
