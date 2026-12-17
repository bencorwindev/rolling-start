package io.rollingstart.server;

import io.rollingstart.AcademyContract;
import io.rollingstart.AcademyExitReason;
import io.rollingstart.CarNumber;
import io.rollingstart.ContractEndReason;
import io.rollingstart.ContractType;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.ScoringSystem;
import io.rollingstart.Season;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import io.rollingstart.engine.Dynasties;
import io.rollingstart.engine.HallOfFame;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// The news for one season, worked out from stored facts: the preseason (what the
// offseason before it changed), each round's stories, and the champions. Every
// item has a headline and the drivers and teams it's about, for links.
final class NewsViews {
    private NewsViews(){}

    private static final int NOTABLE_RETIREMENT_WINS = 1;   // retirements worth a headline of their own
    private static final int UPSET_EXPECTED = 6;            // a winner expected this far down is an upset
    private static final int LOW_GRID_WIN = 10;             // winning from this far back is news

    private static final class Item {
        final String section;   // "preseason", "round", "champions"
        final int round;
        final int order;
        final String headline;
        final List<Map<String, Object>> drivers = new ArrayList<>();
        final List<Map<String, Object>> teams = new ArrayList<>();
        final List<Map<String, Object>> owners = new ArrayList<>();   // 2.0
        Long raceId;            // 2.0: the race it's about, for its story
        Item(String section, int round, int order, String headline){
            this.section = section;
            this.round = round;
            this.order = order;
            this.headline = headline;
        }
    }

    // Seasons that have any news: every started season, plus the next one once an offseason is under way
    static List<Integer> years(World world){
        List<Integer> years = new ArrayList<>();
        for(Season s : world.seasons())
            years.add(s.getYear());
        if(world.phase() == World.Phase.OFFSEASON)
            years.add(world.upcomingYear());
        return years;
    }

    static Map<String, Object> news(World world, int year){
        List<Item> items = new ArrayList<>();
        preseason(world, year, items);
        Optional<Season> season = world.seasons().stream().filter(s -> s.getYear() == year).findFirst();
        if(season.isPresent()){
            for(Series series : world.allSeries())
                if(season.get().getCalendars().containsKey(series.getId())){
                    rounds(world, season.get(), series, items);
                    playoffs(world, season.get(), series, items);
                    winRuns(world, season.get(), series, items);
                }
            midSeasonMoves(world, year, items);
            if(season.get().isClosed())
                champions(world, season.get(), items);
        }
        items.sort(Comparator.comparingInt((Item i) -> sectionOrder(i.section)).thenComparingInt(i -> i.round).thenComparingInt(i -> i.order));
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Item item : items){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("section", item.section);
            row.put("round", item.round == 0 ? null : item.round);
            if(item.round != 0 && season.isPresent()){   // label rounds by week; a doubled week's later race days say which
                int week = season.get().weekOf(item.round);
                row.put("week", week);
                row.put("raceDay", season.get().hasDoubledWeeks() ? item.round - firstRoundOfWeek(season.get(), week) + 1 : 1);
            }
            row.put("headline", item.headline);
            row.put("drivers", item.drivers);
            row.put("teams", item.teams);
            row.put("owners", item.owners);
            row.put("raceId", item.raceId);
            rows.add(row);
        }
        return Map.of("year", year, "items", rows, "years", years(world));
    }

    private static int sectionOrder(String section){
        return switch(section){
            case "preseason" -> 0;
            case "round" -> 1;
            default -> 2;
        };
    }

    private static int firstRoundOfWeek(Season season, int week){
        int round = 1;
        while(round < season.roundCount() && season.weekOf(round) < week)
            round++;
        return round;
    }

    private static Item add(List<Item> items, String section, int round, int order, String headline){
        Item item = new Item(section, round, order, headline);
        items.add(item);
        return item;
    }

    // ---------------------------------------------------------------- the offseason before this season

    private static void preseason(World world, int year, List<Item> items){
        int closed = year - 1;
        renames(world, closed, items);
        // Drivers who lost their seats when a series cut its cars per team
        for(SeatContract c : world.seatContracts())
            if(c.getEndReason().filter(r -> r == ContractEndReason.SEAT_REMOVED).isPresent() && c.getTerminatedSeason() == year){
                Team team = world.team(c.getTeamId());
                Item item = add(items, "preseason", 0, 5, world.driver(c.getDriverId()).getName() + " loses their seat at " + team.getName(year) + " as the "
                    + world.series(team.getSeriesId()).getName(year) + " cuts to " + plural(world.series(team.getSeriesId()).seatsPerTeam(), "seat") + " per team");
                item.drivers.add(BrowseViews.driverLink(world, c.getDriverId()));
                item.teams.add(BrowseViews.teamLink(world, team.getId(), year));
            }
        // 2.1: a series that became women only, and how many men lost their contracts there
        Map<Long, Long> becameWomenOnly = world.seatContracts().stream()
            .filter(c -> c.isTerminated() && c.getTerminatedSeason() == year && c.getEndReason().filter(r -> r == ContractEndReason.WOMEN_ONLY).isPresent())
            .collect(java.util.stream.Collectors.groupingBy(c -> world.team(c.getTeamId()).getSeriesId(), java.util.TreeMap::new, java.util.stream.Collectors.mapping(SeatContract::getDriverId,
                java.util.stream.Collectors.collectingAndThen(java.util.stream.Collectors.toSet(), ids -> (long) ids.size()))));
        becameWomenOnly.forEach((seriesId, men) -> add(items, "preseason", 0, 5, "The " + world.series(seriesId).getName(year) + " is now women only; "
            + (men == 1 ? "1 man loses his place" : men + " men lose their places")));
        // Champions defending with number 1
        for(CarNumber n : world.carNumbers())
            if(n.getSeason() == year && n.getNumber() == 1){
                Driver d = world.driver(n.getDriverId());
                add(items, "preseason", 0, 1, d.getName() + " will defend the title wearing number 1 in the " + world.series(n.getSeriesId()).getName(year))
                    .drivers.add(BrowseViews.driverLink(world, d.getId()));
            }
        // Retirements and Hall of Fame inductions
        Map<Long, Double> fame = HallOfFame.points(world);
        double threshold = world.getRules().hallOfFame().threshold();
        int quiet = 0;
        for(Driver d : world.drivers()){
            if(d.getStatus() != DriverStatus.RETIRED || d.getRetiredSeason() != closed)
                continue;
            var stats = world.careerStats(d.getId());
            if(fame.getOrDefault(d.getId(), 0.0) >= threshold)
                add(items, "preseason", 0, 2, d.getName() + " retires and enters the Hall of Fame (" + stats.championships() + " titles, " + stats.wins() + " wins)")
                    .drivers.add(BrowseViews.driverLink(world, d.getId()));
            else if(stats.wins() >= NOTABLE_RETIREMENT_WINS || stats.championships() > 0)
                add(items, "preseason", 0, 3, retirementHeadline(world, d, stats))
                    .drivers.add(BrowseViews.driverLink(world, d.getId()));
            else
                quiet++;
        }
        if(quiet > 0)
            add(items, "preseason", 0, 4, plural(quiet, "other driver") + (quiet == 1 ? " retires" : " retire"));
        // 2.1: teams that changed hands
        for(io.rollingstart.TeamSale s : world.getTeamSales())
            if(s.season() == year){
                Item item = add(items, "preseason", 0, world.isPlayers(s.fromOrganizationId()) || world.isPlayers(s.toOrganizationId()) ? 3 : 5, world.organization(s.toOrganizationId()).getName(year) + " buys "
                    + world.team(s.teamId()).getName(closed) + " from " + world.organization(s.fromOrganizationId()).getName(closed) + " for " + dollars(s.price()) + "; it races on in the "
                    + world.series(world.team(s.teamId()).getSeriesId()).getName(year) + " as " + world.team(s.teamId()).getName(year)
                    + (!world.organization(s.fromOrganizationId()).isActive() && world.organization(s.fromOrganizationId()).getInactiveSeason() == closed ? ", and " + world.organization(s.fromOrganizationId()).getName(closed) + " closes" : ""));
                item.teams.add(BrowseViews.teamLink(world, s.teamId(), year));
            }
        // Folds and new teams
        for(Team t : world.teams()){
            if(t.getStatus() == TeamStatus.FOLDED && t.getFoldedSeason() == closed){
                boolean orgGone = !world.organization(t.getOrganizationId()).isActive();
                String owner = world.organization(t.getOrganizationId()).getName(closed);
                String line = orgGone && owner.equals(t.getName(closed)) ? (t.isShutDown() ? " shuts down" : " folds")   // 1.4: not "X folds as X closes"
                    : t.isShutDown() ? (orgGone ? " is shut down as " + owner + " closes" : " is shut down by " + owner)
                    : (orgGone ? " folds as " + owner + " closes" : " is cut by " + owner + " to save money");
                add(items, "preseason", 0, 5, t.getName(closed) + line)
                    .teams.add(BrowseViews.teamLink(world, t.getId(), closed));
            }
            if(t.getFirstSeason() == year && year != world.getFirstYear())
                add(items, "preseason", 0, 6, t.getName(year) + " joins the " + world.series(t.getSeriesId()).getName(year))
                    .teams.add(BrowseViews.teamLink(world, t.getId(), year));
        }
        // Powertrains (2.0)
        for(PowertrainViews.Story story : PowertrainViews.news(world, year)){
            Item item = add(items, "preseason", 0, 6, story.headline());
            story.teamId().ifPresent(id -> item.teams.add(BrowseViews.teamLink(world, id, year)));
        }
        // Votes (2.0)
        for(VoteViews.Story story : VoteViews.news(world, year)){
            Item item = add(items, "preseason", 0, story.players() ? 3 : 6, story.headline());
            if(story.teamId() != null)
                item.teams.add(BrowseViews.teamLink(world, story.teamId(), year));
        }
        // Owners (2.0)
        for(OwnerViews.Story story : OwnerViews.news(world, year)){
            Item item = add(items, "preseason", 0, 4, story.headline());
            story.ownerIds().forEach(id -> item.owners.add(OwnerViews.link(world.owners().owner(id))));
        }
        // Race engineers (2.0)
        for(EngineerViews.Story story : EngineerViews.news(world, year)){
            Item item = add(items, "preseason", 0, 8, story.headline());
            story.driverId().ifPresent(id -> item.drivers.add(BrowseViews.driverLink(world, id)));
            item.teams.add(BrowseViews.teamLink(world, story.teamId(), year));
        }
        // Academy graduations
        for(AcademyContract a : world.academyContracts())
            if(a.getExitReason().filter(r -> r == AcademyExitReason.GRADUATED).isPresent() && a.getExitSeason() == closed){
                Driver d = world.driver(a.getDriverId());
                add(items, "preseason", 0, 7, d.getName() + " graduates from the " + world.organization(a.getOrganizationId()).getName(closed) + " academy to a top-tier seat")
                    .drivers.add(BrowseViews.driverLink(world, d.getId()));
            }
        // Moves into the top tier, and between top-tier teams
        if(year != world.getFirstYear())
            for(SeatContract c : world.seatContracts()){
                if(c.getType() != ContractType.RACE || c.getStartSeason() != year || c.getStartRound() != 1)
                    continue;
                Series series = world.series(world.team(c.getTeamId()).getSeriesId());
                if(!series.isTopTier())
                    continue;
                Optional<Long> previous = lastTeam(world, c.getDriverId(), closed);
                if(previous.isPresent() && previous.get() == c.getTeamId())
                    continue;   // re-signed
                Driver d = world.driver(c.getDriverId());
                String from = previous.map(p -> " from " + world.team(p).getName(closed)).orElse(d.getDebutSeason() == year ? " as a rookie" : "");
                Item item = add(items, "preseason", 0, 8, d.getName() + " joins " + world.team(c.getTeamId()).getName(year) + from);
                item.drivers.add(BrowseViews.driverLink(world, d.getId()));
                item.teams.add(BrowseViews.teamLink(world, c.getTeamId(), year));
            }
        // The biggest buyouts (2.0), and every one the player paid or was paid
        List<io.rollingstart.Buyout> paid = world.getBuyouts().stream().filter(b -> b.season() == year).sorted(Comparator.comparingLong(io.rollingstart.Buyout::amount).reversed()).toList();
        for(int i = 0; i < paid.size(); i++){
            io.rollingstart.Buyout b = paid.get(i);
            boolean players = world.isPlayers(world.team(b.fromTeamId()).getOrganizationId(year)) || world.isPlayers(world.team(b.toTeamId()).getOrganizationId(year));
            if(i >= 3 && !players)
                continue;
            Item item = add(items, "preseason", 0, players ? 5 : 7, world.team(b.toTeamId()).getName(year) + " pay " + world.team(b.fromTeamId()).getName(year) + " " + dollars(b.amount()) + " to buy out " + world.driver(b.driverId()).getName() + "'s contract");
            item.drivers.add(BrowseViews.driverLink(world, b.driverId()));
            item.teams.add(BrowseViews.teamLink(world, b.toTeamId(), year));
            item.teams.add(BrowseViews.teamLink(world, b.fromTeamId(), year));
        }
        long rookies = world.drivers().stream().filter(d -> d.getDebutSeason() == year).count();
        if(rookies > 0 && year != world.getFirstYear())
            add(items, "preseason", 0, 9, rookies + " rookies arrive looking for seats");
    }

    static String dollars(long amount){
        return amount >= 1_000_000 ? String.format(java.util.Locale.ROOT, "$%.1fM", amount / 1e6) : "$" + Math.round(amount / 1e3) + "k";
    }

    // The team the driver last raced for in a season
    private static Optional<Long> lastTeam(World world, long driverId, int year){
        Long team = null;
        for(Series s : world.allSeries())
            for(RaceResult r : world.resultsFor(year, s.getId()))
                for(RaceEntry e : r.getEntries())
                    if(e.driverId() == driverId)
                        team = e.teamId();
        return Optional.ofNullable(team);
    }

    // ---------------------------------------------------------------- the rounds

    private static void rounds(World world, Season season, Series series, List<Item> items){
        int year = season.getYear();
        List<RaceResult> results = world.resultsFor(year, series.getId());
        List<Integer> rounds = season.weekendsFor(series.getId());
        int[] maxFrom = new int[rounds.size() + 1];   // 2.1: the most points the races from each one on can give (each can have its own scoring)
        for(int k = rounds.size() - 1; k >= 0; k--)
            maxFrom[k] = maxFrom[k + 1] + maxPoints(world, series, year, rounds.get(k));
        boolean hasPlayoffs = season.playoffsFor(series.getId()).isPresent();
        Map<Long, Integer> expectedOf = world.expectedPositions(year, series.getId());

        Map<Long, Integer> careerWins = new HashMap<>();
        for(RaceResult r : world.raceResults())
            if(r.getSeason() < year)
                r.raceWinner().ifPresent(w -> careerWins.merge(w.driverId(), 1, Integer::sum));
        Set<Long> winners = new HashSet<>();
        boolean allDifferent = true;
        long streakDriver = -1;
        int streak = 0;
        Map<Long, Integer> points = new HashMap<>();
        boolean clinched = false;
        String name = series.getName(year);

        for(int i = 0; i < results.size(); i++){
            RaceResult r = results.get(i);
            int round = r.getRound();
            String track = world.raceName(r.getSeriesId(), r.getSeason(), r.getRound()).filter(n -> !r.isSprint())   // "at the Indianapolis 500", or "at <track>"
                .map(n -> n.regionMatches(true, 0, "the ", 0, 4) ? n : "the " + n).orElse(world.track(r.getTrackId()).getName(r.getSeason()));
            for(RaceEntry e : r.getEntries())
                points.merge(e.driverId(), e.points(), Integer::sum);
            Optional<RaceEntry> winner = r.winner().filter(w -> w.status().isClassified());
            if(winner.isEmpty())
                continue;
            RaceEntry w = winner.get();
            if(r.isSprint()){   // 2.1: a short item; sprint wins aren't race wins
                Item item = add(items, "round", round, 7, world.driver(w.driverId()).getName() + " wins the sprint at " + track + " (" + name + ")");
                link(item, world, w);
                item.raceId = r.getId();
                continue;
            }
            Driver d = world.driver(w.driverId());
            int before = careerWins.getOrDefault(w.driverId(), 0) + winsEarlierThisSeason(world, year, w.driverId(), r);
            int grid = w.gridPosition().orElse(0), aboutRace = items.size();
            String fromGrid = grid >= LOW_GRID_WIN ? " from " + ordinal(grid) + " on the grid" : "";
            if(before == 0)   // one story for a first win, mentioning a win from far back
                link(add(items, "round", round, 1, d.getName() + " takes a first career win" + fromGrid + " at " + track + " (" + name + ")"), world, w);
            else if(!fromGrid.isEmpty())
                link(add(items, "round", round, 2, d.getName() + " wins" + fromGrid + " at " + track + " (" + name + ")"), world, w);
            Integer exp = expectedOf.get(w.driverId());
            if(exp != null && exp >= UPSET_EXPECTED && before > 0)
                link(add(items, "round", round, 3, "Upset at " + track + ": " + d.getName() + " wins for " + world.team(w.teamId()).getName(year) + " (" + name + ")"), world, w);
            ConditionViews.story(world, r, w, track, name).ifPresent(line -> link(add(items, "round", round, 3, line), world, w));   // 2.0
            items.subList(aboutRace, items.size()).forEach(item -> item.raceId = r.getId());
            if(!winners.add(w.driverId()))
                allDifferent = false;
            if(allDifferent && winners.size() >= 3)
                add(items, "round", round, 4, ordinalWord(winners.size()) + " different winner in " + winners.size() + " races in the " + name);
            if(streakDriver == w.driverId())
                streak++;
            else{
                streakDriver = w.driverId();
                streak = 1;
            }
            if(streak >= 3)
                link(add(items, "round", round, 5, d.getName() + " makes it " + streak + " wins in a row in the " + name), world, w);
            // Title clinched: the lead is out of reach with the races left
            int left = (int) rounds.subList(i + 1, rounds.size()).stream().filter(x -> !season.isSprint(series.getId(), x)).count();
            if(!clinched && left > 0 && !hasPlayoffs){   // with playoffs, the title is decided in them
                List<Map.Entry<Long, Integer>> table = points.entrySet().stream().sorted(Map.Entry.<Long, Integer>comparingByValue().reversed()).toList();
                if(table.size() > 1 && table.get(0).getValue() - table.get(1).getValue() > maxFrom[i + 1]){
                    clinched = true;
                    Driver leader = world.driver(table.get(0).getKey());
                    add(items, "round", round, 6, leader.getName() + " clinches the " + name + " title with " + plural(left, "race") + " to spare")
                        .drivers.add(BrowseViews.driverLink(world, leader.getId()));
                }
            }
        }
    }

    // The most points one driver can score in a race: win, pole, fastest lap, qualifying, laps led and stages
    private static int maxPoints(World world, Series series, int year, int round){
        ScoringSystem scoring = world.scoringFor(series.getId(), year, round);
        return scoring.pointsForPosition(1) + scoring.getPoleBonus() + scoring.getFastestLapBonus()
            + scoring.qualifyingPointsForGrid(1) + scoring.getLedLapBonus() + scoring.getMostLapsLedBonus()
            + world.stageEndLaps(series.getId(), year, round).size() * (scoring.getStagePoints().isEmpty() ? 0 : scoring.stagePointsForPosition(1));
    }

    // 1.4: a team's tenth win in a row, every fifth after it, and the race that ends the run
    private static void winRuns(World world, Season season, Series series, List<Item> items){
        int year = season.getYear();
        for(Dynasties.WinRun run : Dynasties.winRuns(world, series)){
            for(int n = Dynasties.WINS; n <= run.length(); n += 5){
                RaceResult r = run.wins().get(n - 1);
                if(r.getSeason() == year)
                    add(items, "round", r.getRound(), 5, world.team(run.team()).getName(year) + (n == Dynasties.WINS ? " have a dynasty: " : " make it ") + n + " race wins in a row in the " + series.getName(year))
                        .teams.add(BrowseViews.teamLink(world, run.team(), year));
            }
            if(run.endedBy() != null && run.endedBy().getSeason() == year){
                Item over = add(items, "round", run.endedBy().getRound(), 5, possessive(world.team(run.team()).getName(year)) + " run of " + run.length() + " wins in a row in the " + series.getName(year) + " is over");
                over.teams.add(BrowseViews.teamLink(world, run.team(), year));
                run.endedBy().winner().filter(w -> w.status().isClassified()).ifPresent(w -> link(over, world, w));
            }
        }
    }

    // 1.4: three titles in a row, each one after, and the season it ends
    private static int titleRuns(World world, int year, Series series, List<Item> items, int order){
        for(Dynasties.TitleRun run : Dynasties.titleRuns(world, series)){
            String who = run.team() ? world.team(run.holder()).getName(year) : world.driver(run.holder()).getName();
            String kind = run.team() ? " teams' titles" : " titles";
            String line;
            int count = year - run.from() + 1;
            if(year <= run.to() && count == Dynasties.TITLES)
                line = who + (run.team() ? " have" : " has") + " a dynasty: " + count + " " + series.getName(year) + kind + " in a row";
            else if(year <= run.to() && count > Dynasties.TITLES)
                line = who + (run.team() ? " make" : " makes") + " it " + count + " " + series.getName(year) + kind + " in a row";
            else if(run.endedIn() == year)
                line = possessive(who) + " run of " + run.length() + " " + series.getName(year) + kind + " in a row is over";
            else
                continue;
            Item item = add(items, "champions", 0, order++, line);
            if(run.team())
                item.teams.add(BrowseViews.teamLink(world, run.holder(), year));
            else
                item.drivers.add(BrowseViews.driverLink(world, run.holder()));
        }
        return order;
    }

    // The regular season's end, each round's eliminations and the final's line-up
    private static void playoffs(World world, Season season, Series series, List<Item> items){
        int year = season.getYear();
        Optional<io.rollingstart.Playoffs.State> state = world.playoffState(year, series.getId());
        if(state.isEmpty() || !state.get().started())
            return;
        io.rollingstart.PlayoffFormat format = season.playoffsFor(series.getId()).get();
        List<RaceResult> results = world.resultsFor(year, series.getId());
        String name = series.getName(year);
        int regular = season.raceCount(series.getId()) - format.totalRaces();
        int round = results.get(regular - 1).getRound();
        state.get().regularSeasonChampion().ifPresent(d ->
            add(items, "round", round, 7, world.driver(d).getName() + " is the " + name + " regular-season champion")
                .drivers.add(BrowseViews.driverLink(world, d)));
        add(items, "round", round, 8, plural(state.get().qualifiers().size(), "driver") + " make the " + name + " playoffs");
        int last = regular;
        for(int r = 0; r < format.rounds().size(); r++){
            last += format.rounds().get(r).races();
            int playoffRound = r + 1;
            List<Long> out = state.get().eliminatedInRound().entrySet().stream().filter(e -> e.getValue() == playoffRound).map(Map.Entry::getKey)
                .sorted(java.util.Comparator.comparingInt(state.get().order()::indexOf)).toList();
            if(out.isEmpty() || results.size() < last)
                break;
            int at = results.get(last - 1).getRound();
            Item item = add(items, "round", at, 8, names(world, out) + (out.size() == 1 ? " is" : " are") + " out of the " + name + " playoffs");
            out.forEach(d -> item.drivers.add(BrowseViews.driverLink(world, d)));
            if(playoffRound == format.rounds().size()){
                List<Long> finalists = state.get().order().subList(0, format.finalists());
                Item fin = add(items, "round", at, 9, names(world, finalists) + " will race for the " + name + " title");
                finalists.forEach(d -> fin.drivers.add(BrowseViews.driverLink(world, d)));
            }
        }
    }

    private static String names(World world, List<Long> drivers){
        List<String> names = drivers.stream().map(d -> world.driver(d).getName()).toList();
        if(names.size() == 1)
            return names.get(0);
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }

    private static int winsEarlierThisSeason(World world, int year, long driverId, RaceResult upTo){
        int wins = 0;
        for(RaceResult r : world.raceResults())
            if(r.getSeason() == year && r.getId() < upTo.getId() && r.raceWinner().filter(w -> w.driverId() == driverId).isPresent())
                wins++;
        return wins;
    }

    private static void link(Item item, World world, RaceEntry entry){
        item.drivers.add(BrowseViews.driverLink(world, entry.driverId()));
        item.teams.add(BrowseViews.teamLink(world, entry.teamId()));
    }

    // Drops and promotions during the season, with who came in
    private static void midSeasonMoves(World world, int year, List<Item> items){
        for(SeatContract c : world.seatContracts()){
            if(c.getType() != ContractType.RACE || !c.isTerminated() || c.getTerminatedSeason() != year || c.getTerminatedLastRound() == 0)
                continue;
            ContractEndReason reason = c.getEndReason().get();
            if(reason != ContractEndReason.DROPPED && reason != ContractEndReason.PROMOTED)
                continue;
            int round = c.getTerminatedLastRound() + 1;
            Driver d = world.driver(c.getDriverId());
            Team team = world.team(c.getTeamId());
            Optional<SeatContract> replacement = world.contractsOfTeam(team.getId()).stream()
                .filter(n -> n.getType() == ContractType.RACE && n.getStartSeason() == year && n.getStartRound() == round && n.getDriverId() != d.getId()).findFirst();
            String in = replacement.map(n -> "; " + world.driver(n.getDriverId()).getName() + " takes the seat").orElse("; the seat stays empty");
            Item item;
            if(reason == ContractEndReason.DROPPED)
                item = add(items, "round", round, 0, team.getName(year) + " drop " + d.getName() + in);
            else{
                Optional<SeatContract> up = world.contractsOfDriver(d.getId()).stream()
                    .filter(n -> n.getType() == ContractType.RACE && n.getStartSeason() == year && n.getStartRound() == round && n.getTeamId() != team.getId()).findFirst();
                item = add(items, "round", round, 0, d.getName() + " is promoted from " + team.getName(year) + up.map(n -> " to " + world.team(n.getTeamId()).getName(year)).orElse("") + in);
                up.ifPresent(n -> item.teams.add(BrowseViews.teamLink(world, n.getTeamId(), year)));
            }
            item.drivers.add(BrowseViews.driverLink(world, d.getId()));
            replacement.ifPresent(n -> item.drivers.add(BrowseViews.driverLink(world, n.getDriverId())));
            item.teams.add(BrowseViews.teamLink(world, team.getId(), year));
        }
    }

    // Names that changed in the offseason after `closed`, from what was used that season
    private static void renames(World world, int closed, List<Item> items){
        for(io.rollingstart.Pyramid p : world.pyramids())
            renamed(p.getEarlierNames(), closed, p.getName(closed + 1), items, "The ", " pyramid becomes the ");
        for(Series x : world.allSeries())
            renamed(x.getEarlierNames(), closed, x.getName(closed + 1), items, "The ", " becomes the ");
        for(io.rollingstart.Organization o : world.organizations())
            renamed(o.getEarlierNames(), closed, o.getName(closed + 1), items, "", " is now ");
        for(Team t : world.teams())
            if(t.getSales().stream().noneMatch(s -> s.season() == closed + 1))   // 2.1: sales say so themselves
            renamed(t.getEarlierNames(), closed, t.getName(closed + 1), items, "", " races on as ")
                .ifPresent(item -> item.teams.add(BrowseViews.teamLink(world, t.getId(), closed + 1)));
    }

    private static Optional<Item> renamed(List<io.rollingstart.EarlierName> earlier, int closed, String now, List<Item> items, String before, String middle){
        for(io.rollingstart.EarlierName e : earlier)
            if(e.lastSeason() == closed)
                return Optional.of(add(items, "preseason", 0, 0, before + e.name() + middle + now));
        return Optional.empty();
    }

    // ---------------------------------------------------------------- the champions

    private static void champions(World world, Season season, List<Item> items){
        int order = 0;
        for(Series series : world.allSeries()){
            Optional<SeriesStandings> table = season.finalStandings(series.getId());
            if(table.isEmpty())
                continue;
            Driver d = world.driver(table.get().driverChampion());
            int titles = 0;
            for(Season s : world.seasons())
                if(s.isClosed() && s.getYear() <= season.getYear())
                    for(long id : s.getCalendars().keySet())
                        if(s.finalStandings(id).get().driverChampion() == d.getId())
                            titles++;
            String which = titles == 1 ? "a first" : "a " + ordinal(titles);
            int year = season.getYear();
            List<Long> crew = table.get().driverChampions();
            if(crew.size() > 1){   // a shared car's crew shares the title
                Item shared = add(items, "champions", 0, order++, names(world, crew) + " share the " + series.getName(year) + " title");
                crew.forEach(c -> shared.drivers.add(BrowseViews.driverLink(world, c)));
            }
            else
                add(items, "champions", 0, order++, d.getName() + " wins " + which + " " + series.getName(year) + " title").drivers.add(BrowseViews.driverLink(world, d.getId()));
            Team t = world.team(table.get().teamChampion());
            add(items, "champions", 0, order++, t.getName(year) + " take the " + series.getName(year) + " teams' title").teams.add(BrowseViews.teamLink(world, t.getId(), year));
            order = titleRuns(world, year, series, items, order);
        }
    }

    // ---------------------------------------------------------------- words

    private static String plural(long n, String word){
        return n + " " + word + (n == 1 ? "" : "s");
    }

    // "Kiran Roy (India) retires after 1 win and 6 podiums, last with Joe Gibbs Racing in the
    // NASCAR Cup Series"; champions lead with their titles. Team and series as named then.
    static String retirementHeadline(World world, Driver d, io.rollingstart.CareerStats stats){
        String who = d.getName() + " (" + d.getNationality().getDisplayName() + ")";
        String record = stats.championships() > 0
            ? " retires with " + plural(stats.championships(), "title") + ", " + plural(stats.wins(), "win") + " and " + plural(stats.podiums(), "podium")
            : " retires after " + plural(stats.wins(), "win") + " and " + plural(stats.podiums(), "podium");
        RaceResult lastRace = null;
        RaceEntry lastEntry = null;
        for(RaceResult r : world.raceResults())
            for(RaceEntry e : r.getEntries())
                if(e.driverId() == d.getId() && e.status() != io.rollingstart.FinishStatus.DNQ){
                    lastRace = r;
                    lastEntry = e;
                }
        if(lastRace == null)
            return who + record;
        return who + record + ", last with " + world.team(lastEntry.teamId()).getName(lastRace.getSeason())
            + " in the " + world.series(lastRace.getSeriesId()).getName(lastRace.getSeason());
    }

    private static String possessive(String name){
        return name + (name.endsWith("s") ? "'" : "'s");
    }

    static String ordinal(int n){
        int mod100 = n % 100;
        String suffix = mod100 >= 11 && mod100 <= 13 ? "th" : switch(n % 10){ case 1 -> "st"; case 2 -> "nd"; case 3 -> "rd"; default -> "th"; };
        return n + suffix;
    }

    private static String ordinalWord(int n){
        String[] words = {"", "First", "Second", "Third", "Fourth", "Fifth", "Sixth", "Seventh", "Eighth", "Ninth", "Tenth", "Eleventh", "Twelfth"};
        return n < words.length ? words[n] : ordinal(n);
    }
}
