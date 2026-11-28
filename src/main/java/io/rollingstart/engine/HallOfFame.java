package io.rollingstart.engine;

import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.HallOfFameRules;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Hall of fame points from public results only (see HallOfFameRules). Worked out
// on demand, never stored.
public final class HallOfFame {
    private HallOfFame(){}

    public record Entry(long driverId, double points, boolean inducted, int inductedSeason){}

    // Points for every driver who has any
    public static Map<Long, Double> points(World world){
        HallOfFameRules rules = world.getRules().hallOfFame();
        Map<Long, Double> points = new HashMap<>();
        for(RaceResult result : world.raceResults()){
            double weight = weight(world, result.getSeriesId());
            for(RaceEntry e : result.getEntries()){
                double earned = 0;
                int position = e.position().orElse(0);
                if(e.status().isClassified() && position == 1)
                    earned += rules.win();
                else if(e.status().isClassified() && (position == 2 || position == 3))
                    earned += rules.podium();
                if(e.pole())
                    earned += rules.pole();
                if(e.fastestLap())
                    earned += rules.fastestLap();
                if(earned > 0)
                    points.merge(e.driverId(), earned * weight, Double::sum);
            }
        }
        for(Season season : world.seasons())
            if(season.isClosed())
                for(long seriesId : season.getCalendars().keySet())
                    season.finalStandings(seriesId).ifPresent(table ->
                        table.driverChampions().forEach(champion -> points.merge(champion, rules.championship() * weight(world, seriesId), Double::sum)));
        points.replaceAll((driver, total) -> Math.round(total * 100.0) / 100.0);
        return points;
    }

    public static double pointsOf(World world, long driverId){
        return points(world).getOrDefault(driverId, 0.0);
    }

    // Retired drivers at or above the threshold, best first
    public static List<Entry> inductees(World world){
        return entries(world, true);
    }

    // Active drivers already past the threshold, best first
    public static List<Entry> watchList(World world){
        return entries(world, false);
    }

    private static List<Entry> entries(World world, boolean retired){
        double threshold = world.getRules().hallOfFame().threshold();
        List<Entry> entries = new ArrayList<>();
        for(Map.Entry<Long, Double> e : points(world).entrySet()){
            Driver driver = world.driver(e.getKey());
            boolean isRetired = driver.getStatus() == DriverStatus.RETIRED;
            if(isRetired == retired && e.getValue() >= threshold)
                entries.add(new Entry(driver.getId(), e.getValue(), isRetired, isRetired ? driver.getRetiredSeason() : 0));
        }
        entries.sort(Comparator.comparingDouble((Entry e) -> -e.points()).thenComparingLong(Entry::driverId));
        return entries;
    }

    // Pyramid prestige x tier score: the top tier of the top pyramid counts 1
    public static double weight(World world, long seriesId){
        Series series = world.series(seriesId);
        return world.pyramid(series.getPyramidId()).getPrestige() * world.getRules().market().tierScore(series.getTier());
    }
}
