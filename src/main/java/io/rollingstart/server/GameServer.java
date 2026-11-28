package io.rollingstart.server;

import io.rollingstart.CarNumber;
import io.rollingstart.Driver;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.PlannedTeam;
import io.rollingstart.RaceEntry;
import io.rollingstart.RaceResult;
import io.rollingstart.RankedStanding;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.SeriesStandings;
import io.rollingstart.Standing;
import io.rollingstart.Team;
import io.rollingstart.Track;
import io.rollingstart.World;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.TeamGenerator.TeamDetails;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// The game's local web server: the page and its files from the jar's /web folder,
// and a JSON API under /api. It listens on 127.0.0.1 only, on a free port. Every
// API call must carry the launch token (header X-Token), so other web pages open
// in the browser can't drive the game, and requests must be addressed to
// 127.0.0.1 or localhost (stopping DNS rebinding). One thread handles every
// request, so game actions never overlap.
public final class GameServer {
    private static final Gson GSON = new Gson();
    private final HttpServer http;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final String token;
    private final Game game;
    private final Runnable onQuit;

    public GameServer(Game game, int port, Runnable onQuit) throws IOException {
        this.game = game;
        this.onQuit = onQuit;
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        this.token = HexFormat.of().formatHex(bytes);
        this.http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        http.createContext("/api/", this::api);
        http.createContext("/", this::page);
        http.setExecutor(executor);
    }

    public void start(){
        http.start();
    }

    public void stop(){
        http.stop(0);
        executor.shutdownNow();
    }

    public int port(){
        return http.getAddress().getPort();
    }

    public String token(){
        return token;
    }

    // The address the browser opens: the page with the token for its API calls
    public URI address(){
        return URI.create("http://127.0.0.1:" + port() + "/#token=" + token);
    }

    // ---------------------------------------------------------------- the page

    private static final Map<String, String> TYPES = Map.of(
        "html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8", "css", "text/css; charset=utf-8", "svg", "image/svg+xml", "woff2", "font/woff2");

    private void page(HttpExchange exchange) throws IOException {
        try(exchange){
            if(!hostAllowed(exchange)){
                send(exchange, 403, "text/plain", "Forbidden".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String path = exchange.getRequestURI().getPath();
            if(path.equals("/"))
                path = "/index.html";
            if(!path.matches("/[a-z0-9_-]+\\.(html|js|css|svg|woff2)")){
                send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            try(InputStream in = GameServer.class.getResourceAsStream("/web" + path)){
                if(in == null){
                    send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                String type = TYPES.get(path.substring(path.lastIndexOf('.') + 1));
                send(exchange, 200, type, in.readAllBytes());
            }
        }
    }

    private boolean hostAllowed(HttpExchange exchange){
        String host = exchange.getRequestHeaders().getFirst("Host");
        return host != null && (host.equals("127.0.0.1:" + port()) || host.equals("localhost:" + port()));
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if(body.length > 0)
            try(OutputStream out = exchange.getResponseBody()){
                out.write(body);
            }
    }

    // ---------------------------------------------------------------- the API

    private void api(HttpExchange exchange) throws IOException {
        try(exchange){
            if(!hostAllowed(exchange) || !token.equals(exchange.getRequestHeaders().getFirst("X-Token"))){
                json(exchange, 403, Map.of("error", "Forbidden"));
                return;
            }
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath().substring("/api".length());
            Map<String, String> query = query(exchange.getRequestURI().getRawQuery());
            JsonObject body = method.equals("POST") ? body(exchange) : new JsonObject();
            try{
                Object result = route(method, path, query, body);
                json(exchange, 200, result);
            }
            catch(IllegalArgumentException | IllegalStateException e){
                json(exchange, 400, Map.of("error", e.getMessage() == null ? e.toString() : e.getMessage()));
            }
            catch(IOException e){   // a save that can't be read or written: say why instead of dropping the connection
                json(exchange, 400, Map.of("error", e.getMessage() == null ? "The save couldn't be read or written" : e.getMessage()));
            }
            catch(NotFound e){
                json(exchange, 404, Map.of("error", "Not found"));
            }
            catch(RuntimeException e){
                json(exchange, 500, Map.of("error", "Something went wrong: " + e));
            }
        }
    }

    private static final class NotFound extends RuntimeException {}

    private Object route(String method, String path, Map<String, String> query, JsonObject body) throws IOException {
        boolean post = method.equals("POST");
        switch(path){
            case "/state": return state();
            case "/saves": return game.saves().list();
            case "/quit":
                requirePost(post);
                executor.submit(() -> { stop(); onQuit.run(); });
                return Map.of("ok", true);
            case "/new-quick":
                requirePost(post);
                game.quickStart(string(body, "name"));
                return state();
            case "/delete-save":
                requirePost(post);
                String doomed = SaveManager.checkName(string(body, "name"));
                if(doomed.equals(game.saveName()))
                    throw new IllegalStateException("Close this career before deleting its save");
                game.saves().delete(doomed);
                return game.saves().list();
            case "/close":
                requirePost(post);
                game.close();
                return state();
            case "/load":
                requirePost(post);
                game.load(string(body, "name"));
                return state();
            case "/save-as":
                requirePost(post);
                String name = SaveManager.checkName(string(body, "name"));
                if(game.saves().exists(name))
                    throw new IllegalArgumentException("A save called \"" + name + "\" already exists");
                game.autosave();   // the original keeps everything up to now
                game.saves().save(game.requireWorld(), name);
                game.load(name);
                return state();
            case "/round":
                requirePost(post);
                game.runRound();
                return state();
            case "/finish-season":
                requirePost(post);
                game.finishSeason();
                return state();
            case "/standings": return standings(longParam(query, "series"));
            case "/results": return results(longParam(query, "series"), intParam(query, "round"));
            case "/offseason/advance":
                requirePost(post);
                game.advance();
                return state();
            case "/offseason/finish-additions":
                requirePost(post);
                game.finishAdditions();
                return state();
            case "/offseason/pending-teams": return pendingTeams();
            case "/offseason/name-team":
                requirePost(post);
                nameTeam(body);
                if(game.requireWorld().pendingNewTeams().isEmpty())
                    game.advance();   // every team named: on to the calendars
                else
                    game.autosave();
                return state();
            case "/offseason/suggested-calendars": return calendarsView(OffseasonRunner.suggestedCalendars(game.requireWorld()));
            case "/offseason/calendars":
                requirePost(post);
                game.runner().confirmCalendars(game.requireWorld(), calendars(body));
                game.autosave();
                return state();
            case "/tracks": return tracks();
            case "/universe": return universe();
            case "/drivers": return BrowseViews.drivers(game.requireWorld(), query.get("filter"), query.get("q"));
            case "/driver": return BrowseViews.driver(game.requireWorld(), longParam(query, "id"));
            case "/teams": return BrowseViews.teams(game.requireWorld());
            case "/team": return BrowseViews.team(game.requireWorld(), longParam(query, "id"));
            case "/organizations": return BrowseViews.organizations(game.requireWorld());
            case "/organization": return BrowseViews.organization(game.requireWorld(), longParam(query, "id"));
            case "/history": return BrowseViews.history(game.requireWorld());
            case "/hall-of-fame": return BrowseViews.hallOfFame(game.requireWorld());
            case "/points-progression": return RivalryViews.pointsProgression(game.requireWorld(), longParam(query, "series"), intParam(query, "year"));
            case "/news": {
                World newsWorld = game.requireWorld();
                List<Integer> years = NewsViews.years(newsWorld);
                if(years.isEmpty())
                    return Map.of("year", newsWorld.upcomingYear(), "items", List.of(), "years", years);
                int year = query.containsKey("year") ? intParam(query, "year") : years.get(years.size() - 1);
                return NewsViews.news(newsWorld, year);
            }
            case "/records": return RecordViews.records(game.requireWorld(), query.containsKey("series") && !query.get("series").isEmpty() ? longParam(query, "series") : null);
            case "/final-table": return BrowseViews.finalTable(game.requireWorld(), longParam(query, "series"), intParam(query, "year"));
            case "/new-universe":
                requirePost(post);
                game.newUniverse(string(body, "name"), body.has("year") ? body.get("year").getAsInt() : java.time.Year.now().getValue());
                return state();
            case "/universe/pyramid":
                requirePost(post);
                requireStructureOpen();
                game.requireWorld().addPyramid(string(body, "name"), number(body, "prestige"),
                    new io.rollingstart.RaceLength(io.rollingstart.RaceLength.Kind.valueOf(string(body, "lengthKind")), (int) Math.round(number(body, "lengthValue"))));
                game.autosave();
                return universe();
            case "/universe/scoring":
                requirePost(post);
                requireStructureOpen();
                List<Integer> points = new ArrayList<>();
                body.getAsJsonArray("points").forEach(p -> points.add(p.getAsInt()));
                game.requireWorld().addScoringSystem(string(body, "name"), points, (int) number(body, "pole"), (int) number(body, "fastestLap"), (int) number(body, "fastestLapCutoff"));
                game.autosave();
                return universe();
            case "/universe/series":
                requirePost(post);
                requireStructureOpen();
                game.requireWorld().addSeries(string(body, "name"), (long) number(body, "pyramidId"), (int) number(body, "tier"), (int) number(body, "carsPerTeam"),
                    (int) number(body, "minTeams"), (int) number(body, "maxTeams"), (long) number(body, "scoringSystemId"));
                game.autosave();
                return universe();
            case "/universe/track":
                requirePost(post);
                requireStructureOpen();
                game.requireWorld().addTrack(string(body, "name"), Nationality.valueOf(string(body, "country")), io.rollingstart.TrackType.valueOf(string(body, "type")), (int) number(body, "lengthMetres"));
                game.autosave();
                return universe();
            case "/setup/team":
                requirePost(post);
                Nationality teamNation = Nationality.valueOf(string(body, "nationality"));
                TeamDetails details = body.has("organizationId") && !body.get("organizationId").isJsonNull()
                    ? TeamDetails.existing(string(body, "name"), teamNation, body.get("organizationId").getAsLong())
                    : TeamDetails.withNewOrganization(string(body, "name"), teamNation, string(body, "organizationName"));
                new io.rollingstart.engine.TeamGenerator(game.dice()).foundStartingTeam(game.requireWorld(), (long) number(body, "seriesId"), details);
                game.autosave();
                return universe();
            case "/setup/remove-series":
                requirePost(post);
                game.requireWorld().removeSeries((long) number(body, "seriesId"));
                game.autosave();
                return universe();
            case "/setup/remove-team":
                requirePost(post);
                game.requireWorld().removeStartingTeam((long) number(body, "teamId"));
                game.autosave();
                return universe();
            case "/setup/generate-drivers":
                requirePost(post);
                new io.rollingstart.engine.StartingField(game.dice(), game.names()).generateAndSign(game.requireWorld());
                game.autosave();
                return universe();
            case "/setup/start":
                requirePost(post);
                World setupWorld = game.requireWorld();
                if(setupWorld.phase() != World.Phase.SETUP)
                    throw new IllegalStateException("The career has already started");
                if(setupWorld.drivers().isEmpty())
                    throw new IllegalStateException("Generate the drivers first");
                setupWorld.setCalendars(calendars(body));
                new io.rollingstart.engine.CarNumberEngine(game.dice()).assign(setupWorld);
                setupWorld.startSeason();
                game.autosave();
                return state();
            case "/champions": return champions();
            case "/nationalities": return nationalities();
            default: throw new NotFound();
        }
    }

    // Once a new career's drivers exist, its structure waits for the first offseason's additions
    private void requireStructureOpen(){
        World world = game.requireWorld();
        if(world.phase() == World.Phase.SETUP && !world.drivers().isEmpty())
            throw new IllegalStateException("The drivers are generated, so the universe is fixed until the first offseason");
    }

    private static void requirePost(boolean post){
        if(!post)
            throw new IllegalArgumentException("Use POST for actions");
    }

    // ---------------------------------------------------------------- views

    private Map<String, Object> state(){
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("pause", game.pause().name());
        Optional<World> open = game.world();
        state.put("open", open.isPresent());
        if(open.isEmpty())
            return state;
        World world = open.get();
        state.put("saveName", game.saveName());
        state.put("phase", world.phase().name());
        Optional<Season> current = world.currentSeason();
        state.put("year", current.isPresent() ? current.get().getYear() : world.upcomingYear());
        state.put("completedRounds", current.isPresent() ? world.completedRounds() : 0);
        state.put("roundCount", current.map(Season::roundCount).orElse(0));
        state.put("offseasonStep", world.offseasonStep());
        List<Map<String, Object>> series = new ArrayList<>();
        for(Series s : world.allSeries()){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", s.getId());
            row.put("name", s.getName());
            row.put("abbreviation", s.getAbbreviation());
            row.put("tier", s.getTier());
            row.put("pyramidId", s.getPyramidId());
            row.put("pyramid", world.pyramid(s.getPyramidId()).getName());
            row.put("races", current.isPresent() && current.get().getCalendars().containsKey(s.getId()) ? current.get().raceCount(s.getId()) : 0);
            row.put("racesRun", current.isPresent() ? world.resultsFor(current.get().getYear(), s.getId()).size() : 0);
            series.add(row);
        }
        state.put("series", series);
        List<Map<String, Object>> pyramids = new ArrayList<>();
        world.pyramids().stream().sorted(java.util.Comparator.comparingDouble((io.rollingstart.Pyramid p) -> -p.getPrestige()).thenComparingLong(io.rollingstart.Pyramid::getID))
            .forEach(p -> pyramids.add(Map.of("id", p.getID(), "name", p.getName(), "abbreviation", p.getAbbreviation(), "prestige", p.getPrestige())));
        state.put("pyramids", pyramids);
        return state;
    }

    // Live standings during a season; the final table of the last season otherwise
    private Map<String, Object> standings(long seriesId){
        World world = game.requireWorld();
        Season season = world.currentSeason().get();
        Series series = world.series(seriesId);
        List<Map<String, Object>> drivers = new ArrayList<>();
        List<Map<String, Object>> teams = new ArrayList<>();
        if(world.phase() == World.Phase.IN_SEASON){
            for(RankedStanding s : world.liveDriverStandings(seriesId))
                drivers.add(driverRow(world, s.position(), s.id(), s.points(), seriesId, season.getYear()));
            for(RankedStanding s : world.liveTeamStandings(seriesId))
                teams.add(teamRow(world, s.position(), s.id(), s.points()));
        }
        else{
            Optional<SeriesStandings> table = season.finalStandings(seriesId);
            if(table.isPresent()){
                int position = 1;
                for(Standing s : table.get().drivers())
                    drivers.add(driverRow(world, position++, s.id(), s.points(), seriesId, season.getYear()));
                position = 1;
                for(Standing s : table.get().teams())
                    teams.add(teamRow(world, position++, s.id(), s.points()));
            }
        }
        return Map.of("series", series.getName(), "year", season.getYear(), "final", season.isClosed(), "drivers", drivers, "teams", teams);
    }

    private Map<String, Object> driverRow(World world, int position, long driverId, int points, long seriesId, int year){
        Driver driver = world.driver(driverId);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("position", position);
        row.put("id", driverId);
        row.put("name", driver.getName());
        row.put("code", driver.getCode());
        row.put("nationality", driver.getNationality().name());
        row.put("number", world.carNumber(driverId, seriesId, year).map(CarNumber::getNumber).orElse(null));
        row.put("team", lastTeamName(world, driverId, seriesId, year));
        row.put("teamId", lastTeamId(world, driverId, seriesId, year));
        row.put("points", points);
        return row;
    }

    private static String lastTeamName(World world, long driverId, long seriesId, int year){
        String team = "";
        for(RaceResult result : world.resultsFor(year, seriesId))
            for(RaceEntry entry : result.getEntries())
                if(entry.driverId() == driverId)
                    team = world.team(entry.teamId()).getName();
        return team;
    }

    private static Long lastTeamId(World world, long driverId, long seriesId, int year){
        Long team = null;
        for(RaceResult result : world.resultsFor(year, seriesId))
            for(RaceEntry entry : result.getEntries())
                if(entry.driverId() == driverId)
                    team = entry.teamId();
        return team;
    }

    private static Map<String, Object> teamRow(World world, int position, long teamId, int points){
        Team team = world.team(teamId);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("position", position);
        row.put("id", teamId);
        row.put("name", team.getName());
        row.put("nationality", team.getNationality().name());
        row.put("points", points);
        return row;
    }

    private Map<String, Object> results(long seriesId, int round){
        World world = game.requireWorld();
        int year = world.currentSeason().get().getYear();
        RaceResult result = world.resultOf(seriesId, year, round).orElseThrow(NotFound::new);
        Track track = world.track(result.getTrackId());
        List<Map<String, Object>> entries = new ArrayList<>();
        Map<Long, Integer> numbers = new LinkedHashMap<>();
        for(Team team : world.activeTeamsIn(seriesId)){
            var lineup = world.lineupOf(team.getId(), year, round);
            if(lineup.isEmpty())
                continue;
            List<OptionalInt> cars = world.lineupNumbers(team.getId(), year, round);
            for(int i = 0; i < cars.size(); i++)
                if(lineup.get().getSeats().get(i).isPresent() && cars.get(i).isPresent())
                    numbers.put(lineup.get().getSeats().get(i).getAsLong(), cars.get(i).getAsInt());
        }
        for(RaceEntry entry : result.getEntries()){
            Driver driver = world.driver(entry.driverId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("position", entry.position().isPresent() ? entry.position().getAsInt() : null);
            row.put("driverId", entry.driverId());
            row.put("teamId", entry.teamId());
            row.put("number", numbers.get(entry.driverId()));
            row.put("name", driver.getName());
            row.put("code", driver.getCode());
            row.put("nationality", driver.getNationality().name());
            row.put("team", world.team(entry.teamId()).getName());
            row.put("grid", entry.gridPosition().isPresent() ? entry.gridPosition().getAsInt() : null);
            row.put("status", entry.status().getDisplayName());
            row.put("laps", entry.lapsCompleted().isPresent() ? entry.lapsCompleted().getAsInt() : null);
            row.put("timeMillis", entry.raceTimeMillis().isPresent() ? entry.raceTimeMillis().getAsLong() : null);
            row.put("points", entry.points());
            row.put("pole", entry.pole());
            row.put("fastestLap", entry.fastestLap());
            entries.add(row);
        }
        return Map.of("series", world.series(seriesId).getName(), "round", round, "track", track.getName(), "trackType", track.getTrackType().name(),
            "country", track.getCountry().name(), "laps", result.getTotalLaps(), "entries", entries, "summary", summary(world, result));
    }

    // The race at a glance: winner, pole, fastest lap, the gap to second, lead-lap finishers,
    // the biggest climber from the grid, retirements, and whether it was a first win
    private static Map<String, Object> summary(World world, RaceResult result){
        Map<String, Object> summary = new LinkedHashMap<>();
        List<RaceEntry> entries = result.getEntries();
        Optional<RaceEntry> winner = result.winner();
        winner.ifPresent(w -> {
            summary.put("winner", BrowseViews.driverLink(world, w.driverId()));
            summary.put("winnerTeam", BrowseViews.teamLink(world, w.teamId()));
            summary.put("fromPole", w.pole());
            int wins = 0;
            for(RaceResult r : world.raceResults())
                if(r.getId() <= result.getId() && r.winner().filter(x -> x.driverId() == w.driverId()).isPresent())
                    wins++;
            summary.put("firstWin", wins == 1);
        });
        result.poleSitter().ifPresent(p -> summary.put("pole", BrowseViews.driverLink(world, p.driverId())));
        result.fastestLapHolder().ifPresent(f -> summary.put("fastestLap", BrowseViews.driverLink(world, f.driverId())));
        if(winner.isPresent() && entries.size() > 1){
            RaceEntry first = winner.get();
            RaceEntry second = entries.get(1);
            if(second.status() == io.rollingstart.FinishStatus.FINISHED && second.lapsCompleted().equals(first.lapsCompleted())
                    && second.raceTimeMillis().isPresent() && first.raceTimeMillis().isPresent())
                summary.put("marginMillis", second.raceTimeMillis().getAsLong() - first.raceTimeMillis().getAsLong());
            else if(second.lapsCompleted().isPresent() && first.lapsCompleted().isPresent())
                summary.put("marginLaps", first.lapsCompleted().getAsInt() - second.lapsCompleted().getAsInt());
            int leadLap = 0;
            for(RaceEntry e : entries)
                if(e.status() == io.rollingstart.FinishStatus.FINISHED && e.lapsCompleted().equals(first.lapsCompleted()))
                    leadLap++;
            summary.put("leadLap", leadLap);
        }
        RaceEntry climber = null;
        for(RaceEntry e : entries)
            if(e.status().isClassified() && e.gridPosition().isPresent() && e.position().isPresent()){
                int gain = e.gridPosition().getAsInt() - e.position().getAsInt();
                if(gain > 0 && (climber == null || gain > climber.gridPosition().getAsInt() - climber.position().getAsInt()))
                    climber = e;
            }
        if(climber != null){
            summary.put("climber", BrowseViews.driverLink(world, climber.driverId()));
            summary.put("climbed", climber.gridPosition().getAsInt() - climber.position().getAsInt());
            summary.put("climberFrom", climber.gridPosition().getAsInt());
            summary.put("climberTo", climber.position().getAsInt());
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for(RaceEntry e : entries)
            if(e.status() == io.rollingstart.FinishStatus.DNF_CLASSIFIED || e.status() == io.rollingstart.FinishStatus.DNF_NOT_CLASSIFIED)
                out.add(BrowseViews.driverLink(world, e.driverId()));
        summary.put("retirements", out);
        return summary;
    }

    // The last closed season's driver and team champions in every series
    private List<Map<String, Object>> champions(){
        World world = game.requireWorld();
        Optional<Season> closed = world.seasons().stream().filter(Season::isClosed).reduce((a, b) -> b);
        List<Map<String, Object>> rows = new ArrayList<>();
        if(closed.isEmpty())
            return rows;
        Season season = closed.get();
        for(Series s : world.allSeries()){
            Optional<SeriesStandings> table = season.finalStandings(s.getId());
            if(table.isEmpty())
                continue;
            Driver driver = world.driver(table.get().driverChampion());
            Team team = world.team(table.get().teamChampion());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("year", season.getYear());
            row.put("seriesId", s.getId());
            row.put("series", s.getName());
            row.put("pyramid", world.pyramid(s.getPyramidId()).getName());
            row.put("driverId", driver.getId());
            row.put("teamId", team.getId());
            row.put("driver", driver.getName());
            row.put("driverCode", driver.getCode());
            row.put("driverNationality", driver.getNationality().name());
            row.put("driverPoints", table.get().drivers().get(0).points());
            row.put("team", team.getName());
            row.put("teamNationality", team.getNationality().name());
            row.put("teamPoints", table.get().teams().get(0).points());
            rows.add(row);
        }
        return rows;
    }

    private List<Map<String, Object>> pendingTeams(){
        World world = game.requireWorld();
        List<Map<String, Object>> rows = new ArrayList<>();
        for(PlannedTeam planned : world.pendingNewTeams())
            rows.add(Map.of("seriesId", planned.seriesId(), "series", world.series(planned.seriesId()).getName(), "kind", planned.kind().name()));
        List<Map<String, Object>> organizations = new ArrayList<>();
        for(Organization o : world.organizations())
            if(o.isActive())
                organizations.add(Map.of("id", o.getId(), "name", o.getName()));
        return List.of(Map.of("teams", rows, "organizations", organizations));
    }

    private void nameTeam(JsonObject body){
        World world = game.requireWorld();
        PlannedTeam planned = new PlannedTeam(body.get("seriesId").getAsLong(), PlannedTeam.Kind.valueOf(string(body, "kind")));
        Nationality nationality = Nationality.valueOf(string(body, "nationality"));
        TeamDetails details = body.has("organizationId") && !body.get("organizationId").isJsonNull()
            ? TeamDetails.existing(string(body, "name"), nationality, body.get("organizationId").getAsLong())
            : TeamDetails.withNewOrganization(string(body, "name"), nationality, string(body, "organizationName"));
        game.runner().nameTeam(world, planned, details);
    }

    private Map<String, Object> calendarsView(Map<Long, List<Long>> calendars){
        World world = game.requireWorld();
        List<Map<String, Object>> series = new ArrayList<>();
        for(Series s : world.allSeries())
            series.add(Map.of("id", s.getId(), "name", s.getName(), "tracks", calendars.getOrDefault(s.getId(), List.of())));
        return Map.of("series", series);
    }

    private static Map<Long, List<Long>> calendars(JsonObject body){
        Map<Long, List<Long>> calendars = new LinkedHashMap<>();
        JsonObject given = body.getAsJsonObject("calendars");
        if(given == null)
            throw new IllegalArgumentException("Calendars are required");
        for(String key : given.keySet()){
            List<Long> tracks = new ArrayList<>();
            given.getAsJsonArray(key).forEach(t -> tracks.add(t.getAsLong()));
            calendars.put(Long.parseLong(key), tracks);
        }
        return calendars;
    }

    // Everything built so far, and what may be added now
    private Map<String, Object> universe(){
        World world = game.requireWorld();
        boolean setup = world.phase() == World.Phase.SETUP;
        boolean additions = setup || (world.offseasonStep() == 4 && !world.newTeamsPlanned());
        Map<String, Object> view = new LinkedHashMap<>();
        List<Map<String, Object>> pyramids = new ArrayList<>();
        for(io.rollingstart.Pyramid p : world.pyramids())
            pyramids.add(Map.of("id", p.getID(), "name", p.getName(), "abbreviation", p.getAbbreviation(), "prestige", p.getPrestige(),
                "lengthKind", p.getRaceLength().kind().name(), "lengthValue", p.getRaceLength().value()));
        view.put("pyramids", pyramids);
        List<Map<String, Object>> scoring = new ArrayList<>();
        for(io.rollingstart.ScoringSystem s : world.scoringSystems())
            scoring.add(Map.of("id", s.getId(), "name", s.getName(), "points", s.getRacePoints(), "pole", s.getPoleBonus(), "fastestLap", s.getFastestLapBonus(), "fastestLapCutoff", s.getFastestLapCutoff()));
        view.put("scoringSystems", scoring);
        List<Map<String, Object>> series = new ArrayList<>();
        for(Series s : world.allSeries()){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", s.getId());
            row.put("name", s.getName());
            row.put("abbreviation", s.getAbbreviation());
            row.put("pyramidId", s.getPyramidId());
            row.put("tier", s.getTier());
            row.put("carsPerTeam", s.getCarsPerTeam());
            row.put("minTeams", s.getMinTeams());
            row.put("maxTeams", s.getMaxTeams());
            row.put("scoringSystemId", s.getScoringSystemId());
            row.put("teams", world.activeTeamsIn(s.getId()).size());
            series.add(row);
        }
        view.put("series", series);
        view.put("tracks", tracks());
        List<Map<String, Object>> organizations = new ArrayList<>();
        for(Organization o : world.organizations())
            if(o.isActive())
                organizations.add(Map.of("id", o.getId(), "name", o.getName(), "style", o.getManagementStyle().getDisplayName(), "balance", o.getBalance()));
        view.put("organizations", organizations);
        List<Map<String, Object>> teams = new ArrayList<>();
        for(Team t : world.teams())
            if(t.getStatus() == io.rollingstart.TeamStatus.ACTIVE)
                teams.add(Map.of("id", t.getId(), "name", t.getName(), "seriesId", t.getSeriesId(), "organizationId", t.getOrganizationId(), "nationality", t.getNationality().name()));
        view.put("teams", teams);
        view.put("drivers", world.drivers().size());
        view.put("canAddStructure", additions);
        view.put("canAddTeams", setup && world.drivers().isEmpty());
        boolean full = !world.allSeries().isEmpty() && world.allSeries().stream().allMatch(s -> world.activeTeamsIn(s.getId()).size() >= s.getMinTeams());
        view.put("canGenerateDrivers", setup && world.drivers().isEmpty() && full && !world.tracks().isEmpty());
        view.put("canStart", setup && !world.drivers().isEmpty());
        view.put("minTeamsFloor", world.getRules().universe().minTeamsFloor());
        return view;
    }

    private List<Map<String, Object>> tracks(){
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Track t : game.requireWorld().tracks())
            rows.add(Map.of("id", t.getId(), "name", t.getName(), "type", t.getTrackType().name(), "country", t.getCountry().name(), "lengthMetres", t.getLengthMetres()));
        return rows;
    }

    private static List<Map<String, Object>> nationalities(){
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Nationality n : Nationality.values())
            rows.add(Map.of("code", n.name(), "name", n.getDisplayName()));
        return rows;
    }

    // ---------------------------------------------------------------- request helpers

    private static JsonObject body(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readNBytes(1_000_000);
        if(bytes.length == 0)
            return new JsonObject();
        try{
            return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        catch(RuntimeException e){
            throw new IllegalArgumentException("The request body must be a JSON object");
        }
    }

    private static String string(JsonObject body, String key){
        if(!body.has(key) || body.get(key).isJsonNull())
            throw new IllegalArgumentException("Missing " + key);
        return body.get(key).getAsString();
    }

    private static double number(JsonObject body, String key){
        if(!body.has(key) || body.get(key).isJsonNull())
            throw new IllegalArgumentException("Missing " + key);
        try{
            return body.get(key).getAsDouble();
        }
        catch(RuntimeException e){
            throw new IllegalArgumentException(key + " must be a number");
        }
    }

    private static Map<String, String> query(String raw){
        Map<String, String> query = new LinkedHashMap<>();
        if(raw == null)
            return query;
        for(String part : raw.split("&")){
            int eq = part.indexOf('=');
            if(eq > 0)
                query.put(java.net.URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8), java.net.URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return query;
    }

    private static long longParam(Map<String, String> query, String key){
        try{
            return Long.parseLong(query.get(key));
        }
        catch(RuntimeException e){
            throw new IllegalArgumentException("Missing or invalid " + key);
        }
    }

    private static int intParam(Map<String, String> query, String key){
        return (int) longParam(query, key);
    }

    private static void json(HttpExchange exchange, int status, Object value) throws IOException {
        send(exchange, status, "application/json; charset=utf-8", GSON.toJson(value).getBytes(StandardCharsets.UTF_8));
    }
}
