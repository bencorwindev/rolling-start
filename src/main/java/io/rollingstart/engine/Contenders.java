package io.rollingstart.engine;

import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.Standing;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// 1.4: who the season preview tips for a title (Ben). Judged only on last season's final tables,
// never on ratings, so a tip can be wrong: the driver's points as a share of their champion's
// (less from a lower series), and the same for the team they drive for now. Crewmates of a
// shared car's team are tipped together.
public final class Contenders {
    public static final int TIPPED = 3;
    // Checked on Ben's saves (Dec 2026): the champion was in the top three tips in 66% of A New
    // Racing Universe's titles and 32% of IRL's; last year's champion repeated in 28% and 7%
    static final double DRIVER_SHARE = 0.6;

    private Contenders(){}

    public record Contender(List<Long> drivers, long teamId, double score){}

    // A driver's best finish last season: where, and what it's worth in another series (0-1)
    public record Form(long seriesId, int position, double value){}

    // Seats at round 1, best tip first; nobody without a result to go on
    public static List<Contender> tips(World world, int year, Series series){
        return tips(world, year, series, DRIVER_SHARE);
    }

    static List<Contender> tips(World world, int year, Series series, double driverShare){
        Map<Long, Form> form = form(world, year - 1, series.getId());
        Optional<SeriesStandings> last = table(world, year - 1, series.getId());
        List<Contender> tips = new ArrayList<>();
        for(Team team : world.teams()){
            if(team.getSeriesId() != series.getId())
                continue;
            List<Long> drivers = world.raceDriversOf(team.getId(), year, 1);
            double car = last.map(t -> share(t.teams(), team.getId())).orElse(0.0);
            if(series.getDriversPerCar() > 1 && !drivers.isEmpty()){
                double crew = drivers.stream().mapToDouble(d -> value(form, d)).max().orElse(0);
                tips.add(new Contender(drivers, team.getId(), driverShare * crew + (1 - driverShare) * car));
            }
            else
                for(long d : drivers)
                    tips.add(new Contender(List.of(d), team.getId(), driverShare * value(form, d) + (1 - driverShare) * car));
        }
        tips.removeIf(t -> t.score() <= 0);
        tips.sort(Comparator.comparingDouble((Contender t) -> -t.score()).thenComparing(t -> t.drivers().get(0)));
        return tips;
    }

    // Every driver's form from a season, valued for one series
    public static Map<Long, Form> form(World world, int year, long forSeries){
        double weight = HallOfFame.weight(world, forSeries);
        Map<Long, Form> form = new HashMap<>();
        for(Season season : world.seasons())
            if(season.getYear() == year && season.isClosed())
                for(long id : season.getCalendars().keySet())
                    season.finalStandings(id).ifPresent(table -> {
                        double step = Math.min(1, HallOfFame.weight(world, id) / weight);
                        for(int i = 0; i < table.drivers().size(); i++){
                            long driver = table.drivers().get(i).id();
                            double own = table.isDriverChampion(driver) ? 1 : share(table.drivers(), driver);
                            Form f = new Form(id, i + 1, own * step);
                            form.merge(driver, f, (a, b) -> b.value() > a.value() ? b : a);
                        }
                    });
        return form;
    }

    public static Optional<SeriesStandings> table(World world, int year, long seriesId){
        return world.seasons().stream().filter(s -> s.getYear() == year && s.isClosed() && s.getCalendars().containsKey(seriesId)).findFirst().flatMap(s -> s.finalStandings(seriesId));
    }

    private static double value(Map<Long, Form> form, long driver){
        return form.containsKey(driver) ? form.get(driver).value() : 0;
    }

    private static double share(List<Standing> table, long id){
        int top = table.stream().mapToInt(Standing::points).max().orElse(0);
        return top == 0 ? 0 : table.stream().filter(s -> s.id() == id).mapToDouble(s -> (double) s.points() / top).findFirst().orElse(0);
    }
}
