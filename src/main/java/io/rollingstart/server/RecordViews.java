package io.rollingstart.server;

import io.rollingstart.Driver;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

// The record book, worked out from stored results and final tables: all-time, or
// for one series. Leaderboards show the top ten (ties share a place); single
// records (youngest winner, longest streak...) show the holder and the race.
final class RecordViews {
    private RecordViews(){}

    private static final int TOP = 10;
    static final int WIN_RATE_MIN_STARTS = 50;   // starts needed for the win percentage board

    private static final class Tally {
        int titles, wins, podiums, poles, fastestLaps, starts, points, stageWins, hatTricks, oneTwos, driverTitles, lapsLed, sprintWins;
        final Set<Integer> seasons = new HashSet<>();
        final Set<Long> teams = new HashSet<>();
    }

    // seriesId null = every series
    static Map<String, Object> records(World world, Long seriesId){
        Map<Long, Tally> drivers = new HashMap<>();
        Map<Long, Tally> teams = new HashMap<>();
        Map<String, Object> view = new LinkedHashMap<>();

        RaceEntry youngest = null, oldest = null;
        RaceResult youngestRace = null, oldestRace = null;
        // Win streaks run through each series' races in order
        Map<Long, long[]> streaks = new HashMap<>();   // series -> {driver, length}
        long streakDriver = -1, streakSeries = -1;
        int bestStreak = 0;
        RaceResult streakEnd = null;
        Map<String, Integer> seasonWins = new HashMap<>();   // "year:series:driver" -> wins

        List<RaceResult> results = new ArrayList<>(world.raceResults());
        results.sort(Comparator.comparingInt(RaceResult::getSeason).thenComparingInt(RaceResult::getRound).thenComparingLong(RaceResult::getSeriesId));
        Map<String, Integer> seasonPodiums = new HashMap<>(), seasonPoles = new HashMap<>();   // "year:series:driver"
        Map<String, Set<Long>> seasonWinners = new HashMap<>();   // "year:series" -> winning cars' lead drivers
        Map<Long, Map<Long, Integer>> trackWins = new HashMap<>();   // driver -> track -> wins
        RaceEntry backWin = null, poleKid = null;
        RaceResult backWinRace = null, poleKidRace = null;
        long[] bigMargin = null, smallMargin = null;   // {laps, millis}
        RaceResult bigMarginRace = null, smallMarginRace = null;
        List<Map<String, Object>> guestWins = new ArrayList<>();
        for(RaceResult result : results){
            if(seriesId != null && result.getSeriesId() != seriesId)
                continue;
            List<RaceEntry> cars = result.carLeads();
            Set<RaceEntry> leads = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            leads.addAll(cars);
            if(result.isSprint()){   // 2.1: a sprint adds its points, laps led and sprint wins; the rest is races'
                for(RaceEntry e : result.getEntries()){
                    Tally d = drivers.computeIfAbsent(e.driverId(), k -> new Tally());
                    Tally t = leads.contains(e) ? teams.computeIfAbsent(e.teamId(), k -> new Tally()) : new Tally();
                    boolean won = e.status().isClassified() && e.position().orElse(0) == 1;
                    d.points += e.points(); t.points += e.points();
                    d.lapsLed += e.lapsLed().orElse(0); t.lapsLed += e.lapsLed().orElse(0);
                    if(won){ d.sprintWins++; t.sprintWins++; }
                }
                continue;
            }
            for(RaceEntry e : result.getEntries()){
                boolean started = e.status() != io.rollingstart.FinishStatus.DNQ && e.status() != io.rollingstart.FinishStatus.DNS;
                boolean classified = e.status().isClassified();
                int position = e.position().orElse(0);
                Tally d = drivers.computeIfAbsent(e.driverId(), k -> new Tally());
                // A team's car counts once, however many drivers share it
                Tally t = leads.contains(e) ? teams.computeIfAbsent(e.teamId(), k -> new Tally()) : new Tally();
                if(started){ d.starts++; t.starts++; d.seasons.add(result.getSeason()); d.teams.add(e.teamId()); }
                if(classified && position == 1){ d.wins++; t.wins++; }
                if(classified && position >= 1 && position <= 3){
                    d.podiums++; t.podiums++;
                    seasonPodiums.merge(result.getSeason() + ":" + result.getSeriesId() + ":" + e.driverId(), 1, Integer::sum);
                }
                if(e.pole()){
                    d.poles++; t.poles++;
                    seasonPoles.merge(result.getSeason() + ":" + result.getSeriesId() + ":" + e.driverId(), 1, Integer::sum);
                }
                if(e.fastestLap()){ d.fastestLaps++; t.fastestLaps++; }
                if(classified && position == 1 && e.pole() && e.fastestLap())
                    d.hatTricks++;
                d.stageWins += e.stageWins();
                t.stageWins += e.stageWins();
                d.lapsLed += e.lapsLed().orElse(0);   // 2.1: recorded where the scoring counts them
                t.lapsLed += e.lapsLed().orElse(0);
                d.points += e.points();
                t.points += e.points();
            }
            if(cars.size() > 1 && cars.get(0).position().orElse(0) == 1 && cars.get(1).position().orElse(0) == 2
                    && cars.get(0).status().isClassified() && cars.get(1).status().isClassified() && cars.get(0).teamId() == cars.get(1).teamId())
                teams.computeIfAbsent(cars.get(0).teamId(), k -> new Tally()).oneTwos++;
            var lead = result.winner().filter(w -> w.status().isClassified());
            if(lead.isPresent()){
                RaceEntry w = lead.get();
                seasonWinners.computeIfAbsent(result.getSeason() + ":" + result.getSeriesId(), k -> new HashSet<>()).add(w.driverId());
                for(RaceEntry member : result.crewOf(w))
                    trackWins.computeIfAbsent(member.driverId(), k -> new HashMap<>()).merge(result.getTrackId(), 1, Integer::sum);
                if(w.gridPosition().isPresent() && (backWin == null || w.gridPosition().getAsInt() > backWin.gridPosition().getAsInt())){
                    backWin = w;
                    backWinRace = result;
                }
                if(world.isGuest(w.driverId(), result.getSeason(), result.getRound())){
                    Map<String, Object> row = new LinkedHashMap<>(BrowseViews.driverLink(world, w.driverId()));
                    row.put("detail", world.raceTitle(result) + " " + result.getSeason() + " · " + world.series(result.getSeriesId()).getName(result.getSeason())
                        + " · for " + world.team(w.teamId()).getName(result.getSeason()) + " (" + world.series(world.team(w.teamId()).getSeriesId()).getName(result.getSeason()) + ")");
                    guestWins.add(row);
                }
                if(cars.size() > 1){
                    RaceEntry second = cars.get(1);
                    if(second.lapsCompleted().isPresent() && w.lapsCompleted().isPresent()){
                        long laps = w.lapsCompleted().getAsInt() - second.lapsCompleted().getAsInt();
                        long millis = laps == 0 && second.status() == io.rollingstart.FinishStatus.FINISHED && second.raceTimeMillis().isPresent() && w.raceTimeMillis().isPresent()
                            ? second.raceTimeMillis().getAsLong() - w.raceTimeMillis().getAsLong() : -1;
                        if(laps > 0 || millis >= 0){
                            long[] margin = {laps, Math.max(0, millis)};
                            if(bigMargin == null || compareMargins(margin, bigMargin) > 0){ bigMargin = margin; bigMarginRace = result; }
                            if(laps == 0 && (smallMargin == null || compareMargins(margin, smallMargin) < 0)){ smallMargin = margin; smallMarginRace = result; }
                        }
                    }
                }
            }
            var pole = result.poleSitter();
            if(pole.isPresent()){
                int age = world.driver(pole.get().driverId()).ageAtThisTime(result.getSeason());
                if(poleKid == null || age < world.driver(poleKid.driverId()).ageAtThisTime(poleKidRace.getSeason())){
                    poleKid = pole.get();
                    poleKidRace = result;
                }
            }
            result.winner().filter(w -> w.status().isClassified()).ifPresent(w -> {
                String key = result.getSeason() + ":" + result.getSeriesId() + ":" + w.driverId();
                seasonWins.merge(key, 1, Integer::sum);
            });
            var winner = result.winner().filter(w -> w.status().isClassified());
            if(winner.isPresent()){
                RaceEntry w = winner.get();
                int age = world.driver(w.driverId()).ageAtThisTime(result.getSeason());
                if(youngest == null || age < world.driver(youngest.driverId()).ageAtThisTime(youngestRace.getSeason())){
                    youngest = w;
                    youngestRace = result;
                }
                if(oldest == null || age > world.driver(oldest.driverId()).ageAtThisTime(oldestRace.getSeason())){
                    oldest = w;
                    oldestRace = result;
                }
                long[] streak = streaks.computeIfAbsent(result.getSeriesId(), k -> new long[]{-1, 0});
                if(streak[0] == w.driverId())
                    streak[1]++;
                else{
                    streak[0] = w.driverId();
                    streak[1] = 1;
                }
                if(streak[1] > bestStreak){
                    bestStreak = (int) streak[1];
                    streakDriver = w.driverId();
                    streakSeries = result.getSeriesId();
                    streakEnd = result;
                }
            }
            else
                streaks.remove(result.getSeriesId());
        }

        for(Season season : world.seasons()){
            if(!season.isClosed())
                continue;
            for(Series series : world.allSeries()){
                if(seriesId != null && series.getId() != seriesId)
                    continue;
                var table = season.finalStandings(series.getId());
                if(table.isEmpty())
                    continue;
                SeriesStandings standings = table.get();
                standings.driverChampions().forEach(champion -> drivers.computeIfAbsent(champion, k -> new Tally()).titles++);
                teams.computeIfAbsent(standings.teamChampion(), k -> new Tally()).titles++;
                for(long champion : standings.driverChampions())
                    championTeam(world, season.getYear(), series.getId(), champion)
                        .ifPresent(team -> teams.computeIfAbsent(team, k -> new Tally()).driverTitles++);
            }
        }
        Titles titles = titles(world, seriesId);

        List<Map<String, Object>> driverBoards = new ArrayList<>();
        driverBoards.add(board(world, drivers, "Titles", t -> t.titles, true));
        driverBoards.add(board(world, drivers, "Wins", t -> t.wins, true));
        driverBoards.add(board(world, drivers, "Podiums", t -> t.podiums, true));
        driverBoards.add(board(world, drivers, "Poles", t -> t.poles, true));
        driverBoards.add(board(world, drivers, "Fastest laps", t -> t.fastestLaps, true));
        if(drivers.values().stream().anyMatch(t -> t.stageWins > 0))
            driverBoards.add(board(world, drivers, "Stage wins", t -> t.stageWins, true));
        if(drivers.values().stream().anyMatch(t -> t.sprintWins > 0))
            driverBoards.add(board(world, drivers, "Sprint wins", t -> t.sprintWins, true));
        if(drivers.values().stream().anyMatch(t -> t.lapsLed > 0))
            driverBoards.add(board(world, drivers, "Laps led", t -> t.lapsLed, true));
        driverBoards.add(board(world, drivers, "Starts", t -> t.starts, true));
        driverBoards.add(board(world, drivers, "Points", t -> t.points, true));
        driverBoards.add(board(world, drivers, "Hat-tricks", t -> t.hatTricks, true));
        driverBoards.add(board(world, drivers, "Seasons raced", t -> t.seasons.size(), true));
        driverBoards.add(board(world, drivers, "Teams driven for", t -> t.teams.size(), true));
        driverBoards.add(board(world, drivers, "Wins without a title", t -> t.titles == 0 ? t.wins : 0, true));
        driverBoards.add(board(world, drivers, "Starts without a win", t -> t.wins == 0 ? t.starts : 0, true));
        driverBoards.add(winRateBoard(world, drivers));
        driverBoards.add(trackWinsBoard(world, trackWins));
        view.put("drivers", driverBoards);
        List<Map<String, Object>> teamBoards = new ArrayList<>();
        teamBoards.add(board(world, teams, "Titles", t -> t.titles, false));
        teamBoards.add(board(world, teams, "Wins", t -> t.wins, false));
        teamBoards.add(board(world, teams, "Poles", t -> t.poles, false));
        teamBoards.add(board(world, teams, "Podiums", t -> t.podiums, false));
        teamBoards.add(board(world, teams, "One-two finishes", t -> t.oneTwos, false));
        teamBoards.add(board(world, teams, "Drivers' titles", t -> t.driverTitles, false));
        view.put("teams", teamBoards);

        List<Map<String, Object>> singles = new ArrayList<>();
        if(youngest != null){
            singles.add(single(world, "Youngest winner", youngest.driverId(), world.driver(youngest.driverId()).ageAtThisTime(youngestRace.getSeason()) + " years old", youngestRace));
            singles.add(single(world, "Oldest winner", oldest.driverId(), world.driver(oldest.driverId()).ageAtThisTime(oldestRace.getSeason()) + " years old", oldestRace));
        }
        if(bestStreak > 1)
            singles.add(single(world, "Longest winning streak", streakDriver, bestStreak + " in a row in the " + world.series(streakSeries).getName(streakEnd.getSeason()), streakEnd));
        String mostKey = null;
        for(Map.Entry<String, Integer> e : seasonWins.entrySet())
            if(mostKey == null || e.getValue() > seasonWins.get(mostKey) || (e.getValue().equals(seasonWins.get(mostKey)) && e.getKey().compareTo(mostKey) < 0))
                mostKey = e.getKey();
        if(mostKey != null){
            String[] parts = mostKey.split(":");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", "Most wins in a season");
            row.put("driver", BrowseViews.driverLink(world, Long.parseLong(parts[2])));
            row.put("detail", seasonWins.get(mostKey) + " wins, " + world.series(Long.parseLong(parts[1])).getName(Integer.parseInt(parts[0])) + " " + parts[0]);
            singles.add(row);
        }
        seasonBest(world, singles, seasonPodiums, "Most podiums in a season", "podiums");
        seasonBest(world, singles, seasonPoles, "Most poles in a season", "poles");
        String busiest = null;
        for(Map.Entry<String, Set<Long>> e : seasonWinners.entrySet())
            if(busiest == null || e.getValue().size() > seasonWinners.get(busiest).size() || (e.getValue().size() == seasonWinners.get(busiest).size() && e.getKey().compareTo(busiest) < 0))
                busiest = e.getKey();
        if(busiest != null && seasonWinners.get(busiest).size() > 1){
            String[] parts = busiest.split(":");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", "Most different winners in a season");
            row.put("detail", seasonWinners.get(busiest).size() + " winners, " + world.series(Long.parseLong(parts[1])).getName(Integer.parseInt(parts[0])) + " " + parts[0]);
            singles.add(row);
        }
        if(backWin != null && backWin.gridPosition().getAsInt() > 1)
            singles.add(single(world, "Win from furthest back", backWin.driverId(), "from " + backWin.gridPosition().getAsInt() + ordinalSuffix(backWin.gridPosition().getAsInt()) + " on the grid", backWinRace));
        if(bigMargin != null)
            singles.add(single(world, "Biggest winning margin", bigMarginRace.winner().get().driverId(), marginText(bigMargin), bigMarginRace));
        if(smallMargin != null)
            singles.add(single(world, "Closest finish", smallMarginRace.winner().get().driverId(), marginText(smallMargin), smallMarginRace));
        if(poleKid != null)
            singles.add(single(world, "Youngest pole sitter", poleKid.driverId(), world.driver(poleKid.driverId()).ageAtThisTime(poleKidRace.getSeason()) + " years old", poleKidRace));
        singles.addAll(titles.singles());
        view.put("singles", singles);
        java.util.Collections.reverse(guestWins);   // most recent first
        view.put("guestWins", guestWins.subList(0, Math.min(TOP, guestWins.size())));
        if(seriesId == null)
            view.put("rivalries", RivalryViews.greatest(world));
        return view;
    }

    private interface Stat { int of(Tally t); }

    // Laps first, then time
    private static int compareMargins(long[] a, long[] b){
        return a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]);
    }

    private static String marginText(long[] margin){
        if(margin[0] > 0)
            return "by " + margin[0] + (margin[0] == 1 ? " lap" : " laps");
        return margin[1] == 0 ? "a dead heat" : "by " + String.format(java.util.Locale.ROOT, "%.3f", margin[1] / 1000.0) + "s";
    }

    private static String ordinalSuffix(int n){
        int last2 = n % 100;
        if(last2 >= 11 && last2 <= 13)
            return "th";
        return switch(n % 10){ case 1 -> "st"; case 2 -> "nd"; case 3 -> "rd"; default -> "th"; };
    }

    // The single best season of one count ("year:series:driver" keys), ties to the earliest
    private static void seasonBest(World world, List<Map<String, Object>> singles, Map<String, Integer> counts, String label, String noun){
        String best = null;
        for(Map.Entry<String, Integer> e : counts.entrySet())
            if(best == null || e.getValue() > counts.get(best) || (e.getValue().equals(counts.get(best)) && e.getKey().compareTo(best) < 0))
                best = e.getKey();
        if(best == null)
            return;
        String[] parts = best.split(":");
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("driver", BrowseViews.driverLink(world, Long.parseLong(parts[2])));
        row.put("detail", counts.get(best) + " " + noun + ", " + world.series(Long.parseLong(parts[1])).getName(Integer.parseInt(parts[0])) + " " + parts[0]);
        singles.add(row);
    }

    // The team a champion raced for in their title season (their last entry in that series)
    private static java.util.Optional<Long> championTeam(World world, int year, long seriesId, long driverId){
        Long team = null;
        for(RaceResult r : world.resultsFor(year, seriesId))
            for(RaceEntry e : r.getEntries())
                if(e.driverId() == driverId)
                    team = e.teamId();
        return java.util.Optional.ofNullable(team);
    }

    private static Map<String, Object> winRateBoard(World world, Map<Long, Tally> tallies){
        List<Map.Entry<Long, Tally>> sorted = tallies.entrySet().stream().filter(e -> e.getValue().starts >= WIN_RATE_MIN_STARTS && e.getValue().wins > 0)
            .sorted(Comparator.comparingDouble((Map.Entry<Long, Tally> e) -> -(double) e.getValue().wins / e.getValue().starts).thenComparingLong(Map.Entry::getKey)).toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        for(int i = 0; i < sorted.size() && i < TOP; i++){
            Tally t = sorted.get(i).getValue();
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.driverLink(world, sorted.get(i).getKey()));
            row.put("place", i + 1);
            row.put("value", String.format(java.util.Locale.ROOT, "%.1f%%", 100.0 * t.wins / t.starts));
            row.put("detail", t.wins + " of " + t.starts);
            row.put("active", world.driver(sorted.get(i).getKey()).getStatus() != io.rollingstart.DriverStatus.RETIRED);
            rows.add(row);
        }
        return Map.of("label", "Win percentage", "note", "At least " + WIN_RATE_MIN_STARTS + " starts", "rows", rows);
    }

    // Most wins at one track: each driver's best track
    private static Map<String, Object> trackWinsBoard(World world, Map<Long, Map<Long, Integer>> trackWins){
        record Best(long driver, long track, int wins){}
        List<Best> best = new ArrayList<>();
        trackWins.forEach((driver, tracks) -> tracks.entrySet().stream()
            .max(Comparator.comparingInt((Map.Entry<Long, Integer> e) -> e.getValue()).thenComparingLong(e -> -e.getKey()))
            .ifPresent(e -> best.add(new Best(driver, e.getKey(), e.getValue()))));
        best.sort(Comparator.comparingInt((Best b) -> -b.wins()).thenComparingLong(Best::driver));
        List<Map<String, Object>> rows = new ArrayList<>();
        int place = 0, previous = -1;
        for(int i = 0; i < best.size(); i++){
            Best b = best.get(i);
            if(b.wins() < 2)
                break;
            if(b.wins() != previous)
                place = i + 1;
            if(place > TOP)
                break;
            previous = b.wins();
            Map<String, Object> row = new LinkedHashMap<>(BrowseViews.driverLink(world, b.driver()));
            row.put("place", place);
            row.put("value", b.wins());
            row.put("detail", world.track(b.track()).getName());
            row.put("trackId", b.track());   // 1.4: a layout, if the track has several
            row.put("active", world.driver(b.driver()).getStatus() != io.rollingstart.DriverStatus.RETIRED);
            rows.add(row);
        }
        return Map.of("label", "Most wins at one track", "rows", rows);
    }

    private record Titles(List<Map<String, Object>> singles){}

    // Title records from the final tables: streaks, champions' ages and title margins
    private static Titles titles(World world, Long seriesId){
        List<Map<String, Object>> singles = new ArrayList<>();
        Map<String, Object> streak = null, teamStreak = null;
        int bestStreak = 1, bestTeamStreak = 1;
        int[] young = null, old = null;   // {age, year}
        long youngDriver = -1, oldDriver = -1, youngSeries = -1, oldSeries = -1;
        double bigShare = -1;
        int closest = Integer.MAX_VALUE;
        String bigText = null, closeText = null;
        long bigDriver = -1, closeDriver = -1;
        for(Series series : world.allSeries()){
            if(seriesId != null && series.getId() != seriesId)
                continue;
            Map<Long, Integer> running = new HashMap<>();
            long teamHolder = -1;
            int teamRun = 0;
            List<Season> raced = world.seasons().stream().filter(Season::isClosed).filter(s -> s.finalStandings(series.getId()).isPresent())
                .sorted(Comparator.comparingInt(Season::getYear)).toList();
            for(Season season : raced){
                int year = season.getYear();
                SeriesStandings table = season.finalStandings(series.getId()).get();
                List<Long> champions = table.driverChampions();
                Map<Long, Integer> next = new HashMap<>();
                for(long champion : champions){
                    int run = running.getOrDefault(champion, 0) + 1;
                    next.put(champion, run);
                    if(run > bestStreak){
                        bestStreak = run;
                        streak = new LinkedHashMap<>();
                        streak.put("label", "Most titles in a row");
                        streak.put("driver", BrowseViews.driverLink(world, champion));
                        streak.put("detail", run + " in a row, " + series.getName(year) + " " + (year - run + 1) + "–" + year);
                    }
                    int age = world.driver(champion).ageAtThisTime(year);
                    if(young == null || age < young[0]){ young = new int[]{age, year}; youngDriver = champion; youngSeries = series.getId(); }
                    if(old == null || age > old[0]){ old = new int[]{age, year}; oldDriver = champion; oldSeries = series.getId(); }
                }
                running = next;
                long teamChampion = table.teamChampion();
                teamRun = teamChampion == teamHolder ? teamRun + 1 : 1;
                teamHolder = teamChampion;
                if(teamRun > bestTeamStreak){
                    bestTeamStreak = teamRun;
                    teamStreak = new LinkedHashMap<>();
                    teamStreak.put("label", "Most team titles in a row");
                    teamStreak.put("team", BrowseViews.teamLink(world, teamChampion, year));
                    teamStreak.put("detail", teamRun + " in a row, " + series.getName(year) + " " + (year - teamRun + 1) + "–" + year);
                }
                if(!table.playoffs() && !champions.isEmpty()){   // a playoff final isn't decided on points
                    int top = table.drivers().get(0).points();
                    var runnerUp = table.drivers().stream().filter(d -> !champions.contains(d.id())).findFirst();
                    if(runnerUp.isPresent()){
                        int margin = top - runnerUp.get().points();
                        double share = top == 0 ? 0 : (double) margin / top;
                        String text = margin + (margin == 1 ? " point" : " points") + " over " + world.driver(runnerUp.get().id()).getName() + ", " + series.getName(year) + " " + year;
                        if(share > bigShare){ bigShare = share; bigText = text + " (" + Math.round(share * 100) + "% of the champion's points)"; bigDriver = champions.get(0); }
                        if(margin < closest){ closest = margin; closeText = margin == 0 ? "level on points with " + world.driver(runnerUp.get().id()).getName() + ", won on countback, " + series.getName(year) + " " + year : text; closeDriver = champions.get(0); }
                    }
                }
            }
        }
        if(streak != null)
            singles.add(streak);
        if(teamStreak != null)
            singles.add(teamStreak);
        if(young != null){
            singles.add(seasonSingle(world, "Youngest champion", youngDriver, young[0] + " years old, " + world.series(youngSeries).getName(young[1]) + " " + young[1]));
            singles.add(seasonSingle(world, "Oldest champion", oldDriver, old[0] + " years old, " + world.series(oldSeries).getName(old[1]) + " " + old[1]));
        }
        if(bigText != null)
            singles.add(seasonSingle(world, "Biggest title margin", bigDriver, bigText));
        if(closeText != null)
            singles.add(seasonSingle(world, "Closest title", closeDriver, closeText));
        return new Titles(singles);
    }

    private static Map<String, Object> seasonSingle(World world, String label, long driverId, String detail){
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("driver", BrowseViews.driverLink(world, driverId));
        row.put("detail", detail);
        return row;
    }

    private static Map<String, Object> board(World world, Map<Long, Tally> tallies, String label, Stat stat, boolean drivers){
        List<Map.Entry<Long, Tally>> sorted = tallies.entrySet().stream().filter(e -> stat.of(e.getValue()) > 0)
            .sorted(Comparator.comparingInt((Map.Entry<Long, Tally> e) -> -stat.of(e.getValue())).thenComparingLong(Map.Entry::getKey)).toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        int place = 0, previous = -1;
        for(int i = 0; i < sorted.size(); i++){
            int value = stat.of(sorted.get(i).getValue());
            if(value != previous)
                place = i + 1;
            if(place > TOP)
                break;
            previous = value;
            Map<String, Object> row = new LinkedHashMap<>(drivers ? BrowseViews.driverLink(world, sorted.get(i).getKey()) : BrowseViews.teamLink(world, sorted.get(i).getKey()));
            row.put("place", place);
            row.put("value", value);
            if(drivers)
                row.put("active", world.driver(sorted.get(i).getKey()).getStatus() != io.rollingstart.DriverStatus.RETIRED);
            rows.add(row);
        }
        return Map.of("label", label, "rows", rows);
    }

    private static Map<String, Object> single(World world, String label, long driverId, String detail, RaceResult race){
        Driver driver = world.driver(driverId);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("driver", BrowseViews.driverLink(world, driver.getId()));
        row.put("detail", detail + " · " + world.series(race.getSeriesId()).getName(race.getSeason()) + " " + race.getSeason() + ", " + world.raceTitle(race));
        return row;
    }
}
