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
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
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
        try{
            game.saves().flush();   // 1.3.1: finish the last background autosave
        }
        catch(IOException e){
            System.out.println("Warning: " + e.getMessage());
        }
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
                e.printStackTrace();   // unexpected: show the details in the terminal
                json(exchange, 500, Map.of("error", "Something went wrong: " + e));
            }
        }
    }

    private static final class NotFound extends RuntimeException {}

    private Object route(String method, String path, Map<String, String> query, JsonObject body) throws IOException {
        boolean post = method.equals("POST");
        requireNotOrganizationMode(path);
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
            case "/organization-mode": {   // 2.0
                requirePost(post);
                Game.NewOwner newOwner = new Game.NewOwner(string(body, "owner"), (int) number(body, "age"),
                    OwnerViews.nationality(string(body, "nationality")), io.rollingstart.Gender.valueOf(string(body, "gender")), io.rollingstart.ManagementStyle.valueOf(string(body, "style")),
                    io.rollingstart.StartingMoney.valueOf(string(body, "money")));
                if(present(body, "firstYear"))   // they build it themselves
                    game.buildOrganizationMode(string(body, "name"), (int) number(body, "firstYear"), newOwner);
                else
                    game.organizationMode(string(body, "name"), present(body, "source") ? string(body, "source") : null, newOwner);
                return state();
            }
            case "/styles": return PlayerViews.styles();
            case "/player": return PlayerViews.player(game.requireWorld());
            case "/player/found":
                requirePost(post);
                game.found((long) number(body, "seriesId"), string(body, "organization"), string(body, "team"), OwnerViews.nationality(string(body, "nationality")));
                return state();
            case "/player/take":   // buys an organization, or takes over one in debt
                requirePost(post);
                new io.rollingstart.engine.PlayerEngine(game.dice()).take(game.requireWorld(), (long) number(body, "organizationId"));
                game.autosave();
                return state();
            case "/player/retire":
                requirePost(post);
                retire(body);
                game.openVotes(game.requireWorld());
                game.autosave();
                return state();
            case "/player/find-buyer":
                requirePost(post);
                new io.rollingstart.engine.Succession(game.dice(), game.names()).findBuyer(game.requireWorld());
                game.autosave();
                return PlayerViews.player(game.requireWorld());
            case "/player/sell":
                requirePost(post);
                new io.rollingstart.engine.Succession(game.dice(), game.names()).sell(game.requireWorld());
                game.openVotes(game.requireWorld());   // out of trouble
                game.autosave();
                return state();
            case "/legacy": return OwnerViews.legacy(game.requireWorld(), longParam(query, "owner"));
            case "/family": return OwnerViews.family(game.requireWorld(), longParam(query, "id"));
            case "/player/style":
                requirePost(post);
                game.requireWorld().changePlayerStyle(io.rollingstart.ManagementStyle.valueOf(string(body, "style")));
                game.autosave();
                return state();
            case "/player/money": {   // positive into the organization, negative out of it
                requirePost(post);
                long own = ownOrganization(), amount = (long) number(body, "amount");
                if(amount > 0)
                    game.requireWorld().owners().putIn(own, amount);
                else
                    game.requireWorld().owners().takeOut(own, -amount);
                game.openVotes(game.requireWorld());   // out of trouble
                game.autosave();
                return state();
            }
            case "/player/cut": {
                requirePost(post);
                long cut = (long) number(body, "teamId");
                if(game.requireWorld().team(cut).getOrganizationId() != ownOrganization())
                    throw new IllegalArgumentException("That isn't your team");
                game.requireWorld().foldTeam(cut);
                game.openVotes(game.requireWorld());
                game.autosave();
                return state();
            }
            case "/player/sell-team":   // 2.1
                requirePost(post);
                new io.rollingstart.engine.TeamMarket(game.dice(), game.names()).sell(game.requireWorld(), (long) number(body, "teamId"));
                game.openVotes(game.requireWorld());   // out of trouble
                game.autosave();
                return state();
            case "/player/buy-team":
                requirePost(post);
                new io.rollingstart.engine.TeamMarket(game.dice(), game.names()).buy(game.requireWorld(), (long) number(body, "teamId"), string(body, "name"),
                    body.has("nationality") && !body.get("nationality").isJsonNull() ? Nationality.valueOf(string(body, "nationality")) : null);
                game.autosave();
                return state();
            case "/player/team-nationality":   // 2.1: a team bought this offseason
                requirePost(post);
                game.requireWorld().changeTeamNationality((long) number(body, "teamId"), Nationality.valueOf(string(body, "nationality")));
                game.autosave();
                return state();
            case "/player/area": {
                requirePost(post);
                DecisionViews.own(game.requireWorld());
                game.runArea(io.rollingstart.StaffArea.valueOf(string(body, "area")), body.get("yours").getAsBoolean());
                return state();
            }
            case "/player/contracts": return DecisionViews.contracts(game.requireWorld());
            case "/player/lineups": return DecisionViews.lineups(game.requireWorld());
            case "/player/drops": return DecisionViews.drops(game.requireWorld());
            case "/player/academy": return DecisionViews.academy(game.requireWorld());
            case "/player/engineers": return DecisionViews.engineers(game.requireWorld());
            case "/player/mood":
                return Map.of("mood", DecisionViews.mood(game.requireWorld(), (long) number(body, "driverId"), game.requireWorld().team((long) number(body, "teamId")),
                    io.rollingstart.ContractType.valueOf(string(body, "type")), (long) number(body, "salary")));
            case "/player/offer": {
                requirePost(post);
                requireRuns(io.rollingstart.StaffArea.CONTRACTS);
                boolean accepted = new io.rollingstart.engine.OfferEngine(game.dice()).offer(game.requireWorld(), ownOrganization(), (long) number(body, "driverId"), (long) number(body, "teamId"),
                    io.rollingstart.ContractType.valueOf(string(body, "type")), (int) number(body, "seasons"), (long) number(body, "salary")).isPresent();
                game.autosave();
                return Map.of("accepted", accepted, "state", state());
            }
            case "/player/market": return DecisionViews.market(game.requireWorld(), game.dice());
            case "/player/past-offers": return DecisionViews.pastOffers(game.requireWorld());
            case "/player/bid-mood": {
                io.rollingstart.engine.MarketRounds moods = new io.rollingstart.engine.MarketRounds(game.dice());
                long asked = (long) number(body, "driverId"), pay = (long) number(body, "salary");
                DecisionViews.own(game.requireWorld());
                if(!present(body, "teamId"))
                    return Map.of("mood", DecisionViews.matchMood(game.requireWorld(), moods, asked, pay));
                requireOwnTeam((long) number(body, "teamId"));
                return Map.of("mood", DecisionViews.bidMood(game.requireWorld(), moods, asked, game.requireWorld().team((long) number(body, "teamId")), pay));
            }
            case "/player/bid":
                requirePost(post);
                new io.rollingstart.engine.MarketRounds(game.dice()).bid(game.requireWorld(), (long) number(body, "driverId"), (long) number(body, "teamId"), (int) number(body, "seasons"), (long) number(body, "salary"));
                game.autosave();
                return state();
            case "/player/bid-withdraw":
                requirePost(post);
                new io.rollingstart.engine.MarketRounds(game.dice()).withdraw(game.requireWorld(), (long) number(body, "driverId"));
                game.autosave();
                return state();
            case "/player/match":
                requirePost(post);
                new io.rollingstart.engine.MarketRounds(game.dice()).match(game.requireWorld(), (long) number(body, "driverId"), present(body, "salary") ? (Long) (long) number(body, "salary") : null);
                game.autosave();
                return state();
            case "/player/reserves": {
                requirePost(post);
                List<Long> named = new java.util.ArrayList<>();
                body.getAsJsonArray("drivers").forEach(d -> named.add(d.getAsLong()));
                game.requireWorld().chooseReserves((long) number(body, "teamId"), named);
                game.autosave();
                return state();
            }
            case "/player/market-skip":
                requirePost(post);
                game.skipMarket();
                return state();
            case "/player/release": {
                requirePost(post);
                requireRuns(io.rollingstart.StaffArea.CONTRACTS);
                long released = (long) number(body, "contractId");
                requireOwnTeam(game.requireWorld().seatContract(released).getTeamId());
                game.requireWorld().terminateContract(released, io.rollingstart.ContractEndReason.RELEASE_CLAUSE);
                game.autosave();
                return state();
            }
            case "/player/drop": {
                requirePost(post);
                long dropped = (long) number(body, "contractId");
                requireOwnTeam(game.requireWorld().seatContract(dropped).getTeamId());
                new io.rollingstart.engine.MidSeasonMarket(game.dice()).drop(game.requireWorld(), dropped, present(body, "driverId") ? (Long) (long) number(body, "driverId") : null);
                game.autosave();
                return state();
            }
            case "/player/rest":
                requirePost(post);
                game.requireWorld().restDriver((long) number(body, "driverId"), body.get("rested").getAsBoolean());
                game.autosave();
                return state();
            case "/player/stand-ins":
                requirePost(post);
                game.requireWorld().chooseStandIns((long) number(body, "teamId"), driverIds(body));
                game.autosave();
                return state();
            case "/player/academy-targets":
                requirePost(post);
                game.requireWorld().chooseAcademyTargets(driverIds(body));
                game.autosave();
                return DecisionViews.academy(game.requireWorld());
            case "/player/academy-let-go": {
                requirePost(post);
                requireRuns(io.rollingstart.StaffArea.ACADEMY);
                World academyWorld = game.requireWorld();
                long member = (long) number(body, "driverId");
                academyWorld.exitAcademy(academyWorld.academyOf(member, academyWorld.upcomingYear()).filter(a -> a.getOrganizationId() == ownOrganization())
                    .orElseThrow(() -> new IllegalArgumentException("They aren't in your academy")).getId(), io.rollingstart.AcademyExitReason.DROPPED);
                game.autosave();
                return DecisionViews.academy(academyWorld);
            }
            case "/player/engineer-hire":
                requirePost(post);
                boolean hired = new io.rollingstart.engine.EngineerEngine(game.dice(), game.names()).hireFor(game.requireWorld(), (long) number(body, "engineerId"), (long) number(body, "teamId"), (int) number(body, "seasons"), (long) number(body, "salary")).isPresent();
                game.autosave();
                return Map.of("accepted", hired);
            case "/player/engineer-mood":
                requireOwnTeam((long) number(body, "teamId"));
                return Map.of("mood", DecisionViews.engineerMood(game.requireWorld(), (long) number(body, "engineerId"), (long) number(body, "teamId"), (long) number(body, "salary")));
            case "/player/spending": return DecisionViews.spending(game.requireWorld());
            case "/player/spend":
                requirePost(post);
                requireRuns(io.rollingstart.StaffArea.SPENDING);
                new io.rollingstart.engine.DevelopmentEngine(game.dice()).develop(game.requireWorld(), spendingPlan(body));
                game.autosave();
                return DecisionViews.spending(game.requireWorld());
            case "/player/engineer-let-go":
                requirePost(post);
                new io.rollingstart.engine.EngineerEngine(game.dice(), game.names()).letGo(game.requireWorld(), (long) number(body, "engineerId"));
                game.autosave();
                return DecisionViews.engineers(game.requireWorld());
            case "/player/found-team": {
                requirePost(post);
                Optional<io.rollingstart.Proposal> vote = new io.rollingstart.engine.PlayerEngine(game.dice()).foundAnother(game.requireWorld(), (long) number(body, "seriesId"), string(body, "team"), OwnerViews.nationality(string(body, "nationality")), game.names());
                game.autosave();
                Map<String, Object> founded = new LinkedHashMap<>();
                founded.put("founded", vote.map(io.rollingstart.Proposal::passed).orElse(true));
                founded.put("vote", vote.map(v -> VoteViews.proposal(game.requireWorld(), v)).orElse(null));
                return founded;
            }
            case "/player/votes": return VoteViews.votes(game.requireWorld());
            case "/player/ideas": return VoteViews.ideas(game.requireWorld(), longParam(query, "series"));
            case "/player/guess": {
                World votersOf = game.requireWorld();
                long voting = (long) number(body, "seriesId");
                io.rollingstart.Proposal.Idea idea = idea(body);
                if(idea.kind() == io.rollingstart.Proposal.Kind.NEW_TEAM){
                    if(!io.rollingstart.engine.VoteEngine.needsVote(votersOf, voting))
                        return Map.of("noVote", true);
                    return VoteViews.guess(votersOf, voting, idea, new io.rollingstart.Proposal.Applicant("", null, ownOrganization(), null), null);
                }
                if(!io.rollingstart.engine.VoteEngine.mayPropose(votersOf, voting, idea))
                    throw new IllegalArgumentException("That can't be proposed now");
                return VoteViews.guess(votersOf, voting, idea, null, null);
            }
            case "/player/propose": {
                requirePost(post);
                io.rollingstart.Proposal made = new io.rollingstart.engine.VoteEngine(game.dice(), game.names()).propose(game.requireWorld(), (long) number(body, "seriesId"), idea(body));
                game.autosave();
                return VoteViews.proposal(game.requireWorld(), made);
            }
            case "/player/vote": {
                requirePost(post);
                io.rollingstart.Proposal held = new io.rollingstart.engine.VoteEngine(game.dice(), game.names()).cast(game.requireWorld(), (long) number(body, "id"), body.get("yes").getAsBoolean());
                game.autosave();
                return VoteViews.proposal(game.requireWorld(), held);
            }
            case "/player/continue":
                requirePost(post);
                game.carryOn();
                return state();
            case "/universe/random-tracks":
                requirePost(post);
                io.rollingstart.engine.TrackGenerator.add(game.requireWorld(), (int) number(body, "count"), game.dice(), game.names());
                game.autosave();
                return universe();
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
            case "/offseason/suggested-calendars": return calendarsView(OffseasonRunner.suggestedCalendars(game.requireWorld()), OffseasonRunner.suggestedRaceLengths(game.requireWorld()),
                OffseasonRunner.suggestedWeekends(game.requireWorld()), OffseasonRunner.suggestedGuestRaces(game.requireWorld()), OffseasonRunner.suggestedRaceNames(game.requireWorld()),
                OffseasonRunner.suggestedFormats(game.requireWorld()));
            case "/offseason/calendars":
                requirePost(post);
                JsonObject races = withSprints(body);
                game.runner().confirmCalendars(game.requireWorld(), calendars(races), raceLengths(races), weekends(races), guestRaces(races), raceNames(races), formats(races));
                game.autosave();
                return state();
            case "/tracks": return tracks();
            case "/universe": return universe();
            case "/track-list": return TrackViews.tracks(game.requireWorld());
            case "/race": return StoryViews.race(game.requireWorld(), longParam(query, "id"));   // 2.0
            case "/track": return TrackViews.track(game.requireWorld(), longParam(query, "id"));
            case "/drivers": return BrowseViews.drivers(game.requireWorld(), query.get("filter"), query.get("q"));
            case "/driver": return BrowseViews.driver(game.requireWorld(), longParam(query, "id"));
            case "/engineer": return EngineerViews.engineer(game.requireWorld(), longParam(query, "id"), BrowseViews.currentYear(game.requireWorld()));
            case "/owners": return OwnerViews.owners(game.requireWorld());   // 2.0
            case "/owner": return OwnerViews.owner(game.requireWorld(), longParam(query, "id"));
            case "/owner/edit": {
                requirePost(post);
                long ownerId = (long) number(body, "id");
                game.requireWorld().owners().describe(ownerId, string(body, "name"), (int) number(body, "born"), OwnerViews.nationality(string(body, "nationality")));
                game.autosave();
                return OwnerViews.owner(game.requireWorld(), ownerId);
            }
            case "/teams": return BrowseViews.teams(game.requireWorld());
            case "/team": return BrowseViews.team(game.requireWorld(), longParam(query, "id"));
            case "/organizations": return BrowseViews.organizations(game.requireWorld());
            case "/organization": return BrowseViews.organization(game.requireWorld(), longParam(query, "id"));
            case "/history": return BrowseViews.history(game.requireWorld());
            case "/season-preview": return PreviewViews.preview(game.requireWorld(), query.containsKey("year") ? intParam(query, "year") : null,
                query.containsKey("series") ? longParam(query, "series") : null);
            case "/rookie-classes": return RookieViews.classes(game.requireWorld());
            case "/rookie-class": return RookieViews.rookieClass(game.requireWorld(), intParam(query, "year"));
            case "/dynasties": return DynastyViews.dynasties(game.requireWorld());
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
                game.requireWorld().addPyramid(string(body, "name"), number(body, "prestige"));
                game.autosave();
                return universe();
            case "/universe/scoring":
                requirePost(post);
                requireStructureOpen();
                List<Integer> points = new ArrayList<>();
                body.getAsJsonArray("points").forEach(p -> points.add(p.getAsInt()));
                World scoringWorld = game.requireWorld();
                List<Long> switching = new ArrayList<>();
                if(body.has("seriesIds"))
                    body.getAsJsonArray("seriesIds").forEach(id -> switching.add(id.getAsLong()));
                for(long id : switching)
                    scoringWorld.series(id);   // every series exists before anything is added
                List<Integer> stagePoints = new ArrayList<>();
                if(body.has("stagePoints"))
                    body.getAsJsonArray("stagePoints").forEach(p -> stagePoints.add(p.getAsInt()));
                List<Integer> qualifyingPoints = new ArrayList<>();
                if(body.has("qualifyingPoints"))
                    body.getAsJsonArray("qualifyingPoints").forEach(p -> qualifyingPoints.add(p.getAsInt()));
                long added = scoringWorld.addScoringSystem(string(body, "name"), points, (int) number(body, "pole"), (int) number(body, "fastestLap"), (int) number(body, "fastestLapCutoff"), stagePoints,
                    qualifyingPoints, body.has("ledLap") ? (int) number(body, "ledLap") : 0, body.has("mostLapsLed") ? (int) number(body, "mostLapsLed") : 0).getId();
                for(long id : switching)
                    scoringWorld.changeScoringSystem(id, added);
                game.autosave();
                return universe();
            case "/universe/series-scoring": {   // 1.3.1: at the calendars pause, once the grids are known
                requirePost(post);
                requireStructureOpen();
                game.requireWorld().changeScoringSystem((long) number(body, "seriesId"), (long) number(body, "scoringSystemId"));
                game.autosave();
                return universe();
            }
            case "/universe/series": {
                requirePost(post);
                requireStructureOpen();
                World seriesWorld = game.requireWorld();
                requireTyreChoice(seriesWorld, body, null);
                // 1.3.1: everything checked before the series is added (a refused setting left a half-made series)
                requireSpecToLock(body);
                Series addedSeries = seriesWorld.addSeries(string(body, "name"), (long) number(body, "pyramidId"), (int) number(body, "tier"), (int) number(body, "carsPerTeam"),
                    (int) number(body, "minTeams"), (int) number(body, "maxTeams"), (long) number(body, "scoringSystemId"), raceLength(body),
                    body.has("stages") ? (int) number(body, "stages") : 1, body.has("playoffs") && !body.get("playoffs").isJsonNull() ? playoffFormat(body) : null,
                    specShare(body), discipline(body));
                seriesWorld.changeSpecLock(addedSeries.getId(), specLocked(body));
                seriesWorld.changeElectric(addedSeries.getId(), electric(body));
                seriesWorld.changeWomenOnly(addedSeries.getId(), womenOnly(body));
                if(pitStops(body))
                    chooseTyres(seriesWorld, addedSeries.getId(), body);
                seriesWorld.changeSafetyCars(addedSeries.getId(), safetyCars(body));
                game.autosave();
                return universe();
            }
            case "/universe/class": {
                requirePost(post);
                requireStructureOpen();
                World classWorld = game.requireWorld();
                Series.requireSpecShare(specShare(body));   // 1.3.1: checked before the class is added
                requireSpecToLock(body);
                Series addedClass = classWorld.addClass((long) number(body, "hostSeriesId"), body.has("hostClassName") && !body.get("hostClassName").isJsonNull() ? string(body, "hostClassName") : null,
                    string(body, "className"), (int) number(body, "carsPerTeam"), (int) number(body, "minTeams"), (int) number(body, "maxTeams"), number(body, "paceOffsetPercent") / 100.0);
                if(specShare(body) != null)
                    classWorld.changeSpec(addedClass.getId(), specShare(body));
                classWorld.changeSpecLock(addedClass.getId(), specLocked(body));
                classWorld.changeElectric(addedClass.getId(), electric(body));
                classWorld.changeWomenOnly(addedClass.getId(), womenOnly(body));
                game.autosave();
                return universe();
            }
            case "/universe/rename": {
                requirePost(post);
                World world = game.requireWorld();
                long id = (long) number(body, "id");
                String newName = string(body, "name");
                switch(string(body, "kind")){
                    case "pyramid" -> world.renamePyramid(id, newName);
                    case "series" -> world.renameSeries(id, newName);
                    case "team" -> world.renameTeam(id, newName);
                    case "organization" -> world.renameOrganization(id, newName);
                    case "class" -> world.renameClass(id, newName);
                    default -> throw new IllegalArgumentException("Unknown kind of name");
                }
                game.autosave();
                return universe();
            }
            case "/universe/edit-series": {
                // Only what differs is changed: team limits first, then cars, scoring and race length
                requirePost(post);
                requireStructureOpen();
                World world = game.requireWorld();
                Series target = world.series((long) number(body, "seriesId"));
                int min = (int) number(body, "minTeams"), max = (int) number(body, "maxTeams"), cars = (int) number(body, "carsPerTeam");
                long scoringId = (long) number(body, "scoringSystemId");
                io.rollingstart.RaceLength length = raceLength(body);
                requireTyreChoice(world, body, target.getTyres().orElse(null));
                requireSpecToLock(body);
                if(min != target.getMinTeams() || max != target.getMaxTeams())
                    world.changeTeamLimits(target.getId(), min, max);
                if(cars != target.getCarsPerTeam())
                    world.changeCarsPerTeam(target.getId(), cars);
                if(body.has("driversPerCar") && (int) number(body, "driversPerCar") != target.getDriversPerCar())
                    world.changeDriversPerCar(target.getId(), (int) number(body, "driversPerCar"));
                if(body.has("specPercent") && !java.util.Objects.equals(specShare(body), target.getSpecShare().orElse(null)))
                    world.changeSpec(target.getId(), specShare(body));   // classes set their own
                if(body.has("specLocked") && specLocked(body) != target.isSpecLocked())
                    world.changeSpecLock(target.getId(), specLocked(body));
                if(body.has("womenOnly") && womenOnly(body) != target.isWomenOnly())
                    world.changeWomenOnly(target.getId(), womenOnly(body));
                if(body.has("electric") && electric(body) != target.isElectric())
                    world.changeElectric(target.getId(), electric(body));
                if(body.has("discipline") && !target.isClass() && discipline(body) != target.getDiscipline())
                    world.changeDiscipline(target.getId(), discipline(body));
                if(target.isClass()){   // a class follows its host for everything else
                    if(body.has("paceOffsetPercent") && Math.abs(number(body, "paceOffsetPercent") / 100.0 - target.getPaceOffset()) > 1e-9)
                        world.changePaceOffset(target.getId(), number(body, "paceOffsetPercent") / 100.0);
                    game.autosave();
                    return universe();
                }
                if(scoringId != target.getScoringSystemId())
                    world.changeScoringSystem(target.getId(), scoringId);
                boolean longer = !length.equals(target.getRaceLength());   // or shorter
                if(longer)
                    world.changeRaceLength(target.getId(), length);
                if(body.has("safetyCars") && safetyCars(body) != target.hasSafetyCars())
                    world.changeSafetyCars(target.getId(), safetyCars(body));
                if(body.has("pitStops") && pitStops(body) != target.getTyres().isPresent()){
                    if(pitStops(body))
                        chooseTyres(world, target.getId(), body);
                    else
                        world.changeTyres(target.getId(), null);
                }
                else if(target.getTyres().isPresent() && pickedTyres(body))
                    chooseTyres(world, target.getId(), body);
                else if(longer && target.getTyres().isPresent())
                    tyres().refit(world, target.getId());
                if(body.has("twoTyreTypes") && target.getTyres().filter(t -> t.twoTypes() != twoTypes(body)).isPresent())
                    world.changeTyres(target.getId(), target.getTyres().get().withTwoTypes(twoTypes(body)));
                if(body.has("stages") && (int) number(body, "stages") != target.getStages())
                    world.changeStages(target.getId(), (int) number(body, "stages"));
                if(body.has("playoffs")){
                    io.rollingstart.PlayoffFormat playoffs = body.get("playoffs").isJsonNull() ? null : playoffFormat(body);
                    if(!java.util.Objects.equals(playoffs, target.getPlayoffs().orElse(null)))
                        world.changePlayoffs(target.getId(), playoffs);
                }
                game.autosave();
                return universe();
            }
            case "/universe/edit-track": {   // 1.3: only what differs is changed (the name, then the layout)
                requirePost(post);
                World world = game.requireWorld();
                Track target = world.track((long) number(body, "trackId"));
                if(body.has("name") && !string(body, "name").strip().equals(target.getName()))
                    world.renameTrack(target.getId(), string(body, "name"));
                if(body.has("layoutName") && !body.get("layoutName").getAsString().strip().equals(target.getLayoutName().orElse("")))
                    world.renameLayout(target.getId(), body.get("layoutName").getAsString());   // 1.4; blank clears a main track's
                if(body.has("rainPercent") && !target.isLayout()){   // 2.0: null for its country's
                    Double rain = body.get("rainPercent").isJsonNull() ? null : Double.valueOf(number(body, "rainPercent") / 100.0);
                    if(rain == null || Math.round(rain * 100) != Math.round(target.getRainChance() * 100))
                        world.changeRainChance(target.getId(), rain);
                }
                if(body.has("type")){
                    Nationality country = Nationality.valueOf(string(body, "country"));
                    io.rollingstart.TrackType type = io.rollingstart.TrackType.valueOf(string(body, "type"));
                    int length = (int) number(body, "lengthMetres");
                    if(country != target.getCountry() || type != target.getTrackType() || length != target.getLengthMetres())
                        world.changeTrack(target.getId(), country, type, length);
                }
                if(body.has("discipline"))
                    world.changeTrackDiscipline(target.getId(), discipline(body));
                game.autosave();
                return universe();
            }
            case "/universe/layout":   // 1.4: a new layout of a track
                requirePost(post);
                game.requireWorld().addLayout((long) number(body, "trackId"), string(body, "layoutName"), io.rollingstart.TrackType.valueOf(string(body, "type")), (int) number(body, "lengthMetres"), discipline(body));
                game.autosave();
                return universe();
            case "/universe/join-track":   // 1.4: a track becomes a layout of another
                requirePost(post);
                game.requireWorld().joinTrack((long) number(body, "trackId"), (long) number(body, "mainTrackId"), string(body, "layoutName"));
                game.autosave();
                return universe();
            case "/universe/separate-layout":   // 1.4: and back
                requirePost(post);
                game.requireWorld().separateLayout((long) number(body, "trackId"));
                game.autosave();
                return universe();
            case "/universe/remove-track":
                requirePost(post);
                game.requireWorld().removeTrack((long) number(body, "trackId"));
                game.autosave();
                return universe();
            case "/universe/track":   // tracks change no team or seat, so they stay open in setup after the drivers
                requirePost(post);
                game.requireWorld().addTrack(string(body, "name"), Nationality.valueOf(string(body, "country")), io.rollingstart.TrackType.valueOf(string(body, "type")), (int) number(body, "lengthMetres"),
                    discipline(body));
                game.autosave();
                return universe();
            case "/universe/add-driver": {   // 1.3: the user's own driver, rated as a generated one of that age
                requirePost(post);
                io.rollingstart.Driver newDriver = new io.rollingstart.engine.RookieGenerator(game.dice(), game.names()).custom(game.requireWorld(), string(body, "name"),
                    Nationality.valueOf(string(body, "nationality")), io.rollingstart.Gender.valueOf(string(body, "gender")), (int) number(body, "age"));
                game.autosave();
                Map<String, Object> view = new LinkedHashMap<>(universe());
                view.put("addedDriver", Map.of("id", newDriver.getId(), "name", newDriver.getName()));
                return view;
            }
            case "/setup/team":
                requirePost(post);
                if(present(body, "organizationId"))
                    requireNotPlayers((long) number(body, "organizationId"));
                Nationality teamNation = Nationality.valueOf(string(body, "nationality"));
                TeamDetails details = body.has("organizationId") && !body.get("organizationId").isJsonNull()
                    ? TeamDetails.existing(string(body, "name"), teamNation, body.get("organizationId").getAsLong())
                    : TeamDetails.withNewOrganization(string(body, "name"), teamNation, string(body, "organizationName"));
                new io.rollingstart.engine.TeamGenerator(game.dice()).foundStartingTeam(game.requireWorld(), (long) number(body, "seriesId"), details);
                game.autosave();
                return universe();
            case "/setup/random-teams":   // 1.3: teams with everything rolled, each with its own new organization
                requirePost(post);
                new io.rollingstart.engine.TeamGenerator(game.dice()).randomStartingTeams(game.requireWorld(), (long) number(body, "seriesId"), (int) number(body, "count"), game.names());
                game.autosave();
                return universe();
            case "/setup/copy-team": {   // 1.3: the same team in other series, under the same organization
                requirePost(post);
                requireNotPlayers(game.requireWorld().team((long) number(body, "teamId")).getOrganizationId());
                List<Long> seriesIds = new ArrayList<>();
                body.getAsJsonArray("seriesIds").forEach(e -> seriesIds.add(e.getAsLong()));
                new io.rollingstart.engine.TeamGenerator(game.dice()).copyStartingTeam(game.requireWorld(), (long) number(body, "teamId"), seriesIds);
                game.autosave();
                return universe();
            }
            case "/universe/remove-pyramid":   // 1.3: a pyramid with no series (harmless even once the drivers are generated)
                requirePost(post);
                game.requireWorld().removePyramid((long) number(body, "pyramidId"));
                game.autosave();
                return universe();
            case "/setup/remove-series":
                requirePost(post);
                game.requireWorld().removeSeries((long) number(body, "seriesId"));
                game.autosave();
                return universe();
            case "/offseason/shut-down-team":
                requirePost(post);
                game.requireWorld().shutDownTeam((long) number(body, "teamId"));
                game.autosave();
                return state();
            case "/offseason/shut-down-organization":
                requirePost(post);
                game.requireWorld().shutDownOrganization((long) number(body, "organizationId"));
                game.autosave();
                return state();
            case "/setup/remove-team":
                requirePost(post);
                game.requireWorld().removeStartingTeam((long) number(body, "teamId"));
                game.autosave();
                return universe();
            case "/setup/generate-drivers":
                requirePost(post);
                if(game.requireWorld().player().isPresent() && game.requireWorld().playerOrganization().isEmpty())
                    throw new IllegalStateException("Found your organization first");
                new io.rollingstart.engine.StartingField(game.dice(), game.names()).generateAndSign(game.requireWorld());
                game.autosave();
                return universe();
            case "/setup/calendar-draft": {   // 2.1: the editor's draft, kept in the save until the start
                requirePost(post);
                JsonElement draft = body.get("draft");
                if(draft != null && !draft.isJsonNull() && !draft.isJsonObject())
                    throw new IllegalArgumentException("A calendar draft is a JSON object");
                game.requireWorld().setSetupCalendarDraft(draft == null || draft.isJsonNull() ? null : draft.toString());
                game.autosave();
                return Map.of("saved", true);
            }
            case "/setup/start":
                requirePost(post);
                World setupWorld = game.requireWorld();
                if(setupWorld.phase() != World.Phase.SETUP)
                    throw new IllegalStateException("The career has already started");
                if(setupWorld.drivers().isEmpty())
                    throw new IllegalStateException("Generate the drivers first");
                JsonObject firstRaces = withSprints(body);
                setupWorld.setCalendars(calendars(firstRaces), raceLengths(firstRaces), weekends(firstRaces), guestRaces(firstRaces), formats(firstRaces));
                setupWorld.setRaceNames(raceNames(firstRaces));
                new io.rollingstart.engine.CarNumberEngine(game.dice()).assign(setupWorld);
                new io.rollingstart.engine.PowertrainEngine(game.dice()).fillGaps(setupWorld);   // a series whose cars changed since the drivers arrived
                new io.rollingstart.engine.EngineerEngine(game.dice(), game.names()).fillGaps(setupWorld);
                setupWorld.startSeason();
                game.autosave();
                return state();
            case "/champions": return champions();
            case "/nationalities": return nationalities();
            default: throw new NotFound();
        }
    }

    // Once a new career's drivers exist, its structure waits for the first offseason's additions
    // "playoffs": { qualifiers, rounds: [{ races, advancing }], finalRaces, finalRule, winPoints, stageWinPoints, seedBonus }
    private static io.rollingstart.PlayoffFormat playoffFormat(JsonObject body){
        try{
            io.rollingstart.PlayoffFormat format = new Gson().fromJson(body.get("playoffs"), io.rollingstart.PlayoffFormat.class);
            if(format == null || format.finalRule() == null)
                throw new IllegalArgumentException("The playoffs need a final rule");
            return format;
        }
        catch(IllegalArgumentException e){
            throw e;
        }
        catch(RuntimeException e){
            for(Throwable cause = e.getCause(); cause != null; cause = cause.getCause())
                if(cause instanceof IllegalArgumentException invalid)
                    throw invalid;   // the format's own check, e.g. a round that doesn't cut the field
            throw new IllegalArgumentException("The playoff format couldn't be read");
        }
    }

    // pitStops: whether a series' races have tyres and pit stops (2.0); missing for no
    private static boolean pitStops(JsonObject body){
        return body.has("pitStops") && body.get("pitStops").getAsBoolean();
    }
    // safetyCars: safety cars and red flags (2.0); missing for yes
    private static boolean safetyCars(JsonObject body){
        return !body.has("safetyCars") || body.get("safetyCars").getAsBoolean();
    }
    // Who makes a series' tyres: tyreSupplier names one already in the game; newTyres asks for a new
    // one with that many dry tyres (0: the game picks how many); missing for the game's choice,
    // or to keep the one the series has
    private static boolean pickedTyres(JsonObject body){
        return present(body, "tyreSupplier") || present(body, "newTyres");
    }
    private static boolean present(JsonObject body, String key){
        return body.has(key) && !body.get(key).isJsonNull();
    }
    private static void requireTyreChoice(World world, JsonObject body, io.rollingstart.TyreSupply now){
        if(!body.has("pitStops") || !pitStops(body))
            return;
        if(present(body, "tyreSupplier"))
            now = io.rollingstart.engine.TyreEngine.requireSupplier(world, string(body, "tyreSupplier"));
        else if(present(body, "newTyres") && (number(body, "newTyres") < 0 || number(body, "newTyres") > io.rollingstart.TyreSupply.MAX_SLICKS))
            throw new IllegalArgumentException("A tyre supplier has 1 to " + io.rollingstart.TyreSupply.MAX_SLICKS + " dry tyres");
        boolean isNew = !present(body, "tyreSupplier") && present(body, "newTyres");
        if(twoTypes(body) && (isNew ? number(body, "newTyres") == 1 : now != null && !now.hasTwoKinds()))
            throw new IllegalArgumentException("A supplier with one dry tyre has nothing to switch to, so cars can't have to use two types");
    }
    private void chooseTyres(World world, long seriesId, JsonObject body){
        if(present(body, "tyreSupplier"))
            tyres().supplyFrom(world, seriesId, string(body, "tyreSupplier"), twoTypes(body));
        else if(present(body, "newTyres"))
            tyres().supplyNew(world, seriesId, (int) number(body, "newTyres"), twoTypes(body));
        else
            tyres().supply(world, seriesId, twoTypes(body));
    }
    // twoTyreTypes: whether every car has to use two kinds of dry tyre; missing for no
    private static boolean twoTypes(JsonObject body){
        return present(body, "twoTyreTypes") && body.get("twoTyreTypes").getAsBoolean();
    }
    private io.rollingstart.engine.TyreEngine tyres(){
        return new io.rollingstart.engine.TyreEngine(game.dice(), game.names());
    }

    // electric: whether a series races electric powertrains (2.0); missing for no
    private static boolean womenOnly(JsonObject body){   // 2.1
        return body.has("womenOnly") && body.get("womenOnly").getAsBoolean();
    }
    private static boolean electric(JsonObject body){
        return body.has("electric") && body.get("electric").getAsBoolean();
    }

    // specLocked: a spec series its teams can't vote out of (2.1); missing for no
    private static boolean specLocked(JsonObject body){
        return body.has("specLocked") && body.get("specLocked").getAsBoolean();
    }
    private static void requireSpecToLock(JsonObject body){
        if(specLocked(body) && specShare(body) == null)
            throw new IllegalArgumentException("Only a spec series can be locked as spec");
    }

    // specPercent: a spec series' team share in percent (0 to 100); missing or null for an ordinary series
    private static Double specShare(JsonObject body){
        if(!body.has("specPercent") || body.get("specPercent").isJsonNull())
            return null;
        return Math.round(number(body, "specPercent")) / 100.0;
    }

    // lengthKind LAPS, DISTANCE, MILES or TIME; lengthValue in laps, metres (both distances) or minutes
    private static io.rollingstart.RaceLength raceLength(JsonObject body){
        return new io.rollingstart.RaceLength(io.rollingstart.RaceLength.Kind.valueOf(string(body, "lengthKind")), (int) Math.round(number(body, "lengthValue")));
    }

    // {teams: {teamId: {AREA: dollars}}, powertrains: {seriesId: {supplierId: null to build, amount}}}
    // next: HEIR, NEW or nobody
    private void retire(JsonObject body){
        io.rollingstart.engine.Succession succession = new io.rollingstart.engine.Succession(game.dice(), game.names());
        World world = game.requireWorld();
        if(!present(body, "next")){
            succession.stop(world);
            return;
        }
        String name = string(body, "name");
        int age = (int) number(body, "age");
        io.rollingstart.Gender gender = io.rollingstart.Gender.valueOf(string(body, "gender"));
        io.rollingstart.ManagementStyle style = io.rollingstart.ManagementStyle.valueOf(string(body, "style"));
        if(string(body, "next").equals("HEIR"))
            succession.toHeir(world, name, age, gender, style);
        else
            succession.toNewOwner(world, name, age, OwnerViews.nationality(string(body, "nationality")), gender, style);
    }
    private static io.rollingstart.Proposal.Idea idea(JsonObject body){
        return new io.rollingstart.Proposal.Idea(io.rollingstart.Proposal.Kind.valueOf(string(body, "kind")), present(body, "trackId") ? (Long) body.get("trackId").getAsLong() : null,
            present(body, "otherId") ? (Long) body.get("otherId").getAsLong() : null, present(body, "supplier") ? body.get("supplier").getAsString() : null);
    }
    private static io.rollingstart.engine.DevelopmentEngine.Plan spendingPlan(JsonObject body){
        Map<Long, Map<io.rollingstart.DevelopmentArea, Long>> teams = new java.util.LinkedHashMap<>();
        Map<Long, io.rollingstart.engine.DevelopmentEngine.Choice> powertrains = new java.util.LinkedHashMap<>();
        if(present(body, "teams"))
            body.getAsJsonObject("teams").entrySet().forEach(t -> {
                Map<io.rollingstart.DevelopmentArea, Long> amounts = new java.util.LinkedHashMap<>();
                t.getValue().getAsJsonObject().entrySet().forEach(a -> amounts.put(io.rollingstart.DevelopmentArea.valueOf(a.getKey()), a.getValue().getAsLong()));
                teams.put(Long.valueOf(t.getKey()), amounts);
            });
        if(present(body, "powertrains"))
            body.getAsJsonObject("powertrains").entrySet().forEach(s -> {
                JsonObject choice = s.getValue().getAsJsonObject();
                powertrains.put(Long.valueOf(s.getKey()), new io.rollingstart.engine.DevelopmentEngine.Choice(present(choice, "supplierId") ? (Long) choice.get("supplierId").getAsLong() : null, present(choice, "amount") ? choice.get("amount").getAsLong() : 0));
            });
        return new io.rollingstart.engine.DevelopmentEngine.Plan(teams, powertrains);
    }

    private void requireRuns(io.rollingstart.StaffArea area){
        if(!game.requireWorld().playerRuns(area, ownOrganization()))
            throw new IllegalStateException("Your staff decide this; take it over first");
    }
    private void requireOwnTeam(long teamId){
        if(game.requireWorld().team(teamId).getOrganizationId() != ownOrganization())
            throw new IllegalArgumentException("That isn't your team");
    }
    private static List<Long> driverIds(JsonObject body){
        List<Long> ids = new ArrayList<>();
        body.getAsJsonArray("drivers").forEach(d -> ids.add(d.getAsLong()));
        return ids;
    }

    private long ownOrganization(){
        return game.requireWorld().playerOrganization().orElseThrow(() -> new IllegalStateException("You don't own an organization")).getId();
    }

    // 2.0: an owner has no commissioner powers once the first season starts; tracks can still be added
    private void requireNotOrganizationMode(String path){
        if(game.world().filter(w -> w.player().isPresent() && w.phase() != World.Phase.SETUP).isEmpty())
            return;
        boolean allowed = List.of("/universe", "/universe/track", "/universe/layout", "/universe/random-tracks", "/offseason/finish-additions").contains(path);
        if(!allowed && (path.startsWith("/universe") || path.startsWith("/offseason") || path.startsWith("/setup") || path.equals("/owner/edit")))
            throw new IllegalStateException("Owners can't do that in Organization mode");
    }

    // You start with one team, for your own money
    private void requireNotPlayers(long organizationId){
        if(game.requireWorld().isPlayers(organizationId))
            throw new IllegalStateException("Your organization starts with one team");
    }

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
        // The week of the next round and of the last (rounds are weeks unless a series races twice in a week)
        state.put("nextWeek", current.isPresent() && world.completedRounds() < current.get().roundCount() ? current.get().weekOf(world.completedRounds() + 1) : null);
        state.put("weekCount", current.map(c -> c.weekOf(c.roundCount())).orElse(0));
        state.put("offseasonStep", world.offseasonStep());
        state.put("player", PlayerViews.summary(world));   // 2.0; null for a commissioner
        List<Map<String, Object>> series = new ArrayList<>();
        for(Series s : world.allSeries()){
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", s.getId());
            row.put("name", s.getName());
            row.put("abbreviation", s.getAbbreviation());
            row.put("tier", s.getTier());
            row.put("pyramidId", s.getPyramidId());
            row.put("pyramid", world.pyramid(s.getPyramidId()).getName());
            row.put("hostSeriesId", s.getHostSeriesId().orElse(null));
            row.put("className", s.getClassName().orElse(null));
            row.put("races", current.isPresent() && current.get().getCalendars().containsKey(s.getId()) ? current.get().raceCount(s.getId()) : 0);
            row.put("racesRun", current.isPresent() ? world.resultsFor(current.get().getYear(), s.getId()).size() : 0);
            row.put("raceRounds", current.isPresent() && current.get().getCalendars().containsKey(s.getId()) ? current.get().weekendsFor(s.getId()) : List.of());
            row.put("raceWeeks", current.isPresent() && current.get().getCalendars().containsKey(s.getId()) ? current.get().weeksFor(s.getId()) : List.of());
            row.put("raceTitles", current.isPresent() && current.get().getCalendars().containsKey(s.getId())   // parallel: each race's name, or its track's
                ? current.get().weekendsFor(s.getId()).stream().map(w -> world.raceTitle(s.getId(), current.get().getYear(), w)).toList() : List.of());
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
                teams.add(teamRow(world, s.position(), s.id(), s.points(), season.getYear()));
        }
        else{
            Optional<SeriesStandings> table = season.finalStandings(seriesId);
            if(table.isPresent()){
                int position = 1;
                for(Standing s : table.get().drivers())
                    drivers.add(driverRow(world, position++, s.id(), s.points(), seriesId, season.getYear()));
                position = 1;
                for(Standing s : table.get().teams())
                    teams.add(teamRow(world, position++, s.id(), s.points(), season.getYear()));
            }
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("series", series.getName(season.getYear()));
        view.put("year", season.getYear());
        season.specShareFor(seriesId).ifPresent(share -> view.put("specPercent", (int) Math.round(share * 100)));   // this season's spec setting
        if(series.isWomenOnly())
            view.put("womenOnly", true);   // 2.1
        view.put("final", season.isClosed());
        view.put("drivers", drivers);
        view.put("teams", teams);
        view.put("playoffs", playoffInfo(world, season.getYear(), seriesId, drivers));
        return view;
    }

    // Playoff marks for a table's driver rows (added in place), and where the playoffs stand; null without playoffs
    static Map<String, Object> playoffInfo(World world, int year, long seriesId, List<Map<String, Object>> rows){
        Season season = world.season(year);
        Optional<io.rollingstart.PlayoffFormat> format = season.playoffsFor(seriesId);
        if(format.isEmpty())
            return null;
        io.rollingstart.Playoffs.State state = world.playoffState(year, seriesId).get();
        Map<String, Object> info = new LinkedHashMap<>();
        int regular = season.raceCount(seriesId) - format.get().totalRaces();
        info.put("started", state.started());
        info.put("regularRacesLeft", Math.max(0, regular - world.resultsFor(year, seriesId).size()));
        info.put("qualifiers", format.get().qualifiers());
        info.put("round", state.currentRound());
        info.put("rounds", format.get().rounds().size() + 1);
        info.put("advancing", state.advancing());
        info.put("complete", state.complete());
        for(Map<String, Object> row : rows){
            long id = ((Number) row.getOrDefault("id", -1L)).longValue();
            io.rollingstart.Playoffs.Status status = state.status().get(id);
            if(status != null){
                row.put("playoff", status.name());
                row.put("playoffPoints", state.playoffPoints().get(id));
                if(state.eliminatedInRound().containsKey(id))
                    row.put("outInRound", state.eliminatedInRound().get(id));
            }
        }
        return info;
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
                    team = world.team(entry.teamId()).getName(year);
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

    private static Map<String, Object> teamRow(World world, int position, long teamId, int points, int year){
        Team team = world.team(teamId);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("position", position);
        row.put("id", teamId);
        row.put("name", team.getName(year));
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
        io.rollingstart.TyreSupply tyres = world.season(year).tyresFor(seriesId).orElse(null);
        for(RaceEntry entry : result.carLeads()){   // one row per car; a shared car lists its crew
            Driver driver = world.driver(entry.driverId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("position", entry.position().isPresent() ? entry.position().getAsInt() : null);
            row.put("driverId", entry.driverId());
            row.put("teamId", entry.teamId());
            row.put("number", numbers.get(entry.driverId()));
            row.put("name", driver.getName());
            row.put("code", driver.getCode());
            row.put("nationality", driver.getNationality().name());
            row.put("team", world.team(entry.teamId()).getName(year));
            row.put("grid", entry.gridPosition().isPresent() ? entry.gridPosition().getAsInt() : null);
            row.put("status", entry.status().getDisplayName());
            row.put("laps", entry.lapsCompleted().isPresent() ? entry.lapsCompleted().getAsInt() : null);
            row.put("timeMillis", entry.raceTimeMillis().isPresent() ? entry.raceTimeMillis().getAsLong() : null);
            row.put("points", entry.points());
            row.put("stagePoints", entry.stagePoints());
            if(entry.lapsLed().isPresent())
                row.put("lapsLed", entry.lapsLed().getAsInt());
            if(world.isGuest(entry.driverId(), year, round))
                row.put("guest", true);
            List<RaceEntry> crew = result.crewOf(entry);
            if(crew.size() > 1)
                row.put("crew", crew.stream().map(e -> BrowseViews.driverLink(world, e.driverId())).toList());
            row.put("pole", entry.pole());
            row.put("fastestLap", entry.fastestLap());
            row.put("stints", EngineerViews.stints(entry, tyres));   // 2.0; null without pit stops
            row.put("engineer", EngineerViews.inRace(world, result, entry).map(EngineerViews::link).orElse(null));
            entries.add(row);
        }
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("series", world.series(seriesId).getName(year));
        view.put("raceId", result.getId());
        view.put("round", round);
        view.put("track", track.getName(year));
        view.put("trackId", track.getId());
        view.put("raceName", result.isSprint() ? world.raceTitle(result) : world.raceName(seriesId, year, round).orElse(null));
        view.put("sprint", result.isSprint());   // 2.1
        view.put("reversedGrid", result.getReversedGrid());
        view.put("trackType", track.getTrackType(year).name());
        view.put("country", track.getCountry(year).name());
        view.put("laps", result.getTotalLaps());
        view.put("tyreSupplier", tyres == null ? null : tyres.supplier());
        view.put("entries", entries);
        view.put("summary", summary(world, result));
        view.put("conditions", ConditionViews.view(world, result));   // 2.0
        List<Series> group = world.classGroup(seriesId);
        if(group.size() > 1){
            // Every class's cars in one order: class by class (fastest first), each in its own order
            List<Map<String, Object>> overall = new ArrayList<>();
            int position = 1;
            for(Series member : group){
                Optional<RaceResult> classResult = world.resultOf(member.getId(), year, round);
                if(classResult.isEmpty())
                    continue;
                for(RaceEntry entry : classResult.get().carLeads()){
                    Map<String, Object> row = new LinkedHashMap<>();
                    List<RaceEntry> crew = classResult.get().crewOf(entry);
                    if(crew.size() > 1)
                        row.put("crew", crew.stream().map(e -> BrowseViews.driverLink(world, e.driverId())).toList());
                    row.put("position", entry.position().isPresent() ? position++ : null);
                    row.put("classPosition", entry.position().isPresent() ? entry.position().getAsInt() : null);
                    row.put("className", member.getClassName().orElse(member.getName()));
                    row.put("seriesId", member.getId());
                    row.put("driverId", entry.driverId());
                    row.put("name", world.driver(entry.driverId()).getName());
                    row.put("code", world.driver(entry.driverId()).getCode());
                    row.put("nationality", world.driver(entry.driverId()).getNationality().name());
                    row.put("teamId", entry.teamId());
                    row.put("team", world.team(entry.teamId()).getName(year));
                    row.put("status", entry.status().getDisplayName());
                    row.put("laps", entry.lapsCompleted().isPresent() ? entry.lapsCompleted().getAsInt() : null);
                    row.put("timeMillis", entry.raceTimeMillis().isPresent() ? entry.raceTimeMillis().getAsLong() : null);
                    overall.add(row);
                }
            }
            view.put("overall", overall);
            view.put("className", world.series(seriesId).getClassName().orElse(null));
        }
        return view;
    }

    // The race at a glance: winner, pole, fastest lap, the gap to second, lead-lap finishers,
    // the biggest climber from the grid, retirements, and whether it was a first win
    private static Map<String, Object> summary(World world, RaceResult result){
        Map<String, Object> summary = new LinkedHashMap<>();
        List<RaceEntry> entries = result.getEntries();
        List<RaceEntry> cars = result.carLeads();   // one entry per car, so a shared car's crew isn't its own rival
        Optional<RaceEntry> winner = result.winner();
        winner.ifPresent(w -> {
            summary.put("winner", BrowseViews.driverLink(world, w.driverId()));
            summary.put("winnerTeam", BrowseViews.teamLink(world, w.teamId()));
            summary.put("fromPole", w.pole());
            int wins = 0;
            for(RaceResult r : world.raceResults())
                if(r.getId() <= result.getId() && r.raceWinner().filter(x -> x.driverId() == w.driverId()).isPresent())
                    wins++;
            summary.put("firstWin", !result.isSprint() && wins == 1);
        });
        result.poleSitter().ifPresent(p -> summary.put("pole", BrowseViews.driverLink(world, p.driverId())));
        result.fastestLapHolder().ifPresent(f -> summary.put("fastestLap", BrowseViews.driverLink(world, f.driverId())));
        if(winner.isPresent() && cars.size() > 1){
            RaceEntry first = winner.get();
            RaceEntry second = cars.get(1);
            if(second.status() == io.rollingstart.FinishStatus.FINISHED && second.lapsCompleted().equals(first.lapsCompleted())
                    && second.raceTimeMillis().isPresent() && first.raceTimeMillis().isPresent())
                summary.put("marginMillis", second.raceTimeMillis().getAsLong() - first.raceTimeMillis().getAsLong());
            else if(second.lapsCompleted().isPresent() && first.lapsCompleted().isPresent())
                summary.put("marginLaps", first.lapsCompleted().getAsInt() - second.lapsCompleted().getAsInt());
            int leadLap = 0;
            for(RaceEntry e : cars)
                if(e.status() == io.rollingstart.FinishStatus.FINISHED && e.lapsCompleted().equals(first.lapsCompleted()))
                    leadLap++;
            summary.put("leadLap", leadLap);
        }
        RaceEntry climber = null;
        for(RaceEntry e : cars)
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
        List<Map<String, Object>> stages = new ArrayList<>();
        List<Integer> ends = result.getStageEndLaps();
        List<Optional<RaceEntry>> stageWinners = result.stageWinners();
        for(int k = 0; k < ends.size(); k++){
            Map<String, Object> stage = new LinkedHashMap<>();
            stage.put("stage", k + 1);
            stage.put("endLap", ends.get(k));
            stageWinners.get(k).ifPresent(w -> stage.put("winner", BrowseViews.driverLink(world, w.driverId())));
            stages.add(stage);
        }
        summary.put("stages", stages);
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
            row.put("coChampions", table.get().driverChampions().stream().skip(1).map(c -> world.driver(c).getName()).toList());
            row.put("year", season.getYear());
            row.put("seriesId", s.getId());
            row.put("series", s.getName(season.getYear()));
            row.put("pyramid", world.pyramid(s.getPyramidId()).getName(season.getYear()));
            row.put("driverId", driver.getId());
            row.put("teamId", team.getId());
            row.put("driver", driver.getName());
            row.put("driverCode", driver.getCode());
            row.put("driverNationality", driver.getNationality().name());
            row.put("driverPoints", table.get().drivers().get(0).points());
            row.put("team", team.getName(season.getYear()));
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

    // Each series' tracks, with a parallel list of race lengths (null where the race uses the series' length)
    // 2.1: a sprint is shown with the race after it ("sprints": null or { reversed, scoring, length }), and
    // "scoring" gives each race's own scoring system (null: the series')
    private Map<String, Object> calendarsView(Map<Long, List<Long>> calendars, Map<Long, Map<Integer, io.rollingstart.RaceLength>> raceLengths, Map<Long, List<Integer>> weekendsBySeries,
                                              Map<Long, java.util.Set<Integer>> guestRaces, Map<Long, Map<Integer, String>> raceNames, Map<Long, Map<Integer, io.rollingstart.RaceFormat>> formats){
        World world = game.requireWorld();
        List<Map<String, Object>> series = new ArrayList<>();
        Map<Long, List<Integer>> allWeeks = new LinkedHashMap<>();   // weekendsBySeries holds weeks; lengths, guests and names are keyed by round
        calendars.forEach((id, tracks) -> allWeeks.put(id, weekendsBySeries.getOrDefault(id, java.util.stream.IntStream.rangeClosed(1, tracks.size()).boxed().toList())));
        Map<Long, List<Integer>> roundsBySeries = io.rollingstart.Season.roundsFor(allWeeks, io.rollingstart.Season.MAX_ROUNDS_PER_WEEK);
        for(Series s : world.allSeries()){
            List<Long> allTracks = calendars.getOrDefault(s.getId(), List.of());
            List<Integer> allWeeksOf = allWeeks.getOrDefault(s.getId(), List.of());
            List<Integer> allRounds = roundsBySeries.getOrDefault(s.getId(), List.of());
            Map<Integer, io.rollingstart.RaceFormat> own = formats.getOrDefault(s.getId(), Map.of());
            List<Long> tracks = new ArrayList<>();
            List<Integer> weeks = new ArrayList<>();
            List<Map<String, Object>> lengths = new ArrayList<>(), sprints = new ArrayList<>();
            List<Boolean> guests = new ArrayList<>();
            List<String> names = new ArrayList<>();   // parallel with the calendar, null for the track's name
            List<Long> scoring = new ArrayList<>();
            Map<String, Object> sprint = null;
            for(int i = 0; i < allTracks.size(); i++){
                int round = allRounds.get(i);
                io.rollingstart.RaceFormat format = own.getOrDefault(round, io.rollingstart.RaceFormat.NORMAL);
                Map<String, Object> length = lengthView(raceLengths.getOrDefault(s.getId(), Map.of()).get(round));
                if(format.sprint()){
                    sprint = new LinkedHashMap<>();
                    sprint.put("reversed", format.reversedGrid());
                    sprint.put("scoring", format.scoringSystemId().isPresent() ? format.scoringSystemId().getAsLong() : null);
                    sprint.put("length", length);
                    continue;
                }
                tracks.add(allTracks.get(i));
                weeks.add(allWeeksOf.get(i));
                lengths.add(length);
                guests.add(guestRaces.getOrDefault(s.getId(), java.util.Set.of()).contains(round));
                names.add(raceNames.getOrDefault(s.getId(), Map.of()).get(round));
                scoring.add(format.scoringSystemId().isPresent() ? format.scoringSystemId().getAsLong() : null);
                sprints.add(sprint);
                sprint = null;
            }
            Map<String, Object> row = new LinkedHashMap<>(Map.of("id", s.getId(), "name", s.getName(), "tracks", tracks, "lengths", lengths, "weekends", weeks, "guests", guests));
            row.put("names", names);
            row.put("sprints", sprints);
            row.put("scoring", scoring);
            series.add(row);
        }
        return Map.of("series", series);
    }

    private static Map<String, Object> lengthView(io.rollingstart.RaceLength length){
        return length == null ? null : Map.of("kind", length.kind().name(), "value", length.value());
    }

    // 2.1: the calendars as the editor sends them, each sprint with the race after it ("sprints": series
    // ID to a parallel list, null or { reversed, scoring, length }; "scoring": each race's own system or
    // null), as the game has them: the sprint a race of its own just before, in the same week at the same
    // track. The result has "formats": parallel lists, null or { sprint, reversed, scoring }.
    static JsonObject withSprints(JsonObject body){
        JsonObject out = body.deepCopy();
        JsonObject calendars = body.getAsJsonObject("calendars");
        if(calendars == null)
            return out;
        JsonObject sprints = body.has("sprints") ? body.getAsJsonObject("sprints") : new JsonObject();
        JsonObject scoring = body.has("scoring") ? body.getAsJsonObject("scoring") : new JsonObject();
        JsonObject formats = new JsonObject();
        java.util.Map<String, JsonObject> parts = new java.util.LinkedHashMap<>();
        for(String part : List.of("calendars", "weekends", "lengths", "guests", "names")){
            JsonObject expanded = new JsonObject();
            if(body.has(part))
                out.add(part, expanded);
            parts.put(part, expanded);
        }
        for(String key : calendars.keySet()){
            JsonArray tracks = calendars.getAsJsonArray(key);
            JsonArray sprintList = sprints.has(key) ? sprints.getAsJsonArray(key) : new JsonArray();
            JsonArray scoringList = scoring.has(key) ? scoring.getAsJsonArray(key) : new JsonArray();
            java.util.Map<String, JsonArray> lists = new java.util.LinkedHashMap<>();
            for(String part : parts.keySet()){
                JsonArray list = new JsonArray();
                if(!part.equals("calendars") && !(body.has(part) && body.getAsJsonObject(part).has(key)))
                    continue;
                parts.get(part).add(key, list);
                lists.put(part, list);
            }
            JsonArray formatList = new JsonArray();
            for(int i = 0; i < tracks.size(); i++){
                com.google.gson.JsonElement sprint = i < sprintList.size() ? sprintList.get(i) : com.google.gson.JsonNull.INSTANCE;
                com.google.gson.JsonElement own = i < scoringList.size() ? scoringList.get(i) : com.google.gson.JsonNull.INSTANCE;
                if(sprint != null && sprint.isJsonObject()){
                    JsonObject given = sprint.getAsJsonObject();
                    for(Map.Entry<String, JsonArray> list : lists.entrySet()){
                        JsonArray source = list.getKey().equals("calendars") ? tracks : body.getAsJsonObject(list.getKey()).getAsJsonArray(key);
                        switch(list.getKey()){
                            case "lengths" -> list.getValue().add(given.has("length") ? given.get("length") : com.google.gson.JsonNull.INSTANCE);
                            case "names" -> list.getValue().add(com.google.gson.JsonNull.INSTANCE);   // named after its race
                            case "guests" -> list.getValue().add(i < source.size() ? source.get(i) : new com.google.gson.JsonPrimitive(false));
                            default -> list.getValue().add(source.get(i));   // the race's track and week
                        }
                    }
                    JsonObject format = new JsonObject();
                    format.addProperty("sprint", true);
                    format.add("reversed", given.has("reversed") ? given.get("reversed") : new com.google.gson.JsonPrimitive(0));
                    format.add("scoring", given.has("scoring") ? given.get("scoring") : com.google.gson.JsonNull.INSTANCE);
                    formatList.add(format);
                }
                for(Map.Entry<String, JsonArray> list : lists.entrySet()){
                    JsonArray source = list.getKey().equals("calendars") ? tracks : body.getAsJsonObject(list.getKey()).getAsJsonArray(key);
                    list.getValue().add(i < source.size() ? source.get(i) : com.google.gson.JsonNull.INSTANCE);
                }
                if(own != null && !own.isJsonNull()){
                    JsonObject format = new JsonObject();
                    format.add("scoring", own);
                    formatList.add(format);
                }
                else
                    formatList.add(com.google.gson.JsonNull.INSTANCE);
            }
            formats.add(key, formatList);
        }
        out.add("formats", formats);
        return out;
    }

    // "formats" (from withSprints): series ID to a parallel list, null or { sprint, reversed, scoring }; keyed in the game by round
    private static Map<Long, Map<Integer, io.rollingstart.RaceFormat>> formats(JsonObject body){
        Map<Long, List<Integer>> weekends = rounds(body);
        Map<Long, Map<Integer, io.rollingstart.RaceFormat>> formats = new LinkedHashMap<>();
        JsonObject given = body.getAsJsonObject("formats");
        if(given == null)
            return formats;
        for(String key : given.keySet()){
            long id = Long.parseLong(key);
            Map<Integer, io.rollingstart.RaceFormat> rounds = new LinkedHashMap<>();
            JsonArray list = given.getAsJsonArray(key);
            for(int i = 0; i < list.size(); i++){
                if(list.get(i).isJsonNull())
                    continue;
                JsonObject f = list.get(i).getAsJsonObject();
                java.util.OptionalLong scoring = f.has("scoring") && !f.get("scoring").isJsonNull() ? java.util.OptionalLong.of(f.get("scoring").getAsLong()) : java.util.OptionalLong.empty();
                boolean sprint = f.has("sprint") && f.get("sprint").getAsBoolean();
                int reversed = f.has("reversed") && !f.get("reversed").isJsonNull() ? f.get("reversed").getAsInt() : 0;
                rounds.put(weekends.containsKey(id) ? weekends.get(id).get(i) : i + 1, new io.rollingstart.RaceFormat(sprint, reversed, scoring));
            }
            if(!rounds.isEmpty())
                formats.put(id, rounds);
        }
        return formats;
    }

    // Each race's round from the weeks given (Season.roundsFor): its week unless some series races
    // more than once in a week. Lengths, guest races and names are keyed by round.
    private static Map<Long, List<Integer>> rounds(JsonObject body){
        Map<Long, List<Integer>> weeks = weekends(body);
        Map<Long, List<Integer>> all = new LinkedHashMap<>();
        calendars(body).forEach((id, tracks) -> all.put(id, weeks.containsKey(id) && weeks.get(id).size() == tracks.size()
            ? weeks.get(id) : java.util.stream.IntStream.rangeClosed(1, tracks.size()).boxed().toList()));
        return io.rollingstart.Season.roundsFor(all, io.rollingstart.Season.MAX_ROUNDS_PER_WEEK);   // World checks the races a week without sprints
    }

    // "guests": series ID to a list of booleans parallel with its calendar: races open to guests
    private static Map<Long, java.util.Set<Integer>> guestRaces(JsonObject body){
        Map<Long, java.util.Set<Integer>> open = new LinkedHashMap<>();
        JsonObject given = body.getAsJsonObject("guests");
        if(given == null)
            return open;
        Map<Long, List<Integer>> weekends = rounds(body);
        for(String key : given.keySet()){
            long id = Long.parseLong(key);
            java.util.Set<Integer> rounds = new java.util.TreeSet<>();
            JsonArray list = given.getAsJsonArray(key);
            for(int i = 0; i < list.size(); i++)
                if(list.get(i).getAsBoolean())
                    rounds.add(weekends.containsKey(id) ? weekends.get(id).get(i) : i + 1);
            if(!rounds.isEmpty())
                open.put(id, rounds);
        }
        return open;
    }

    // "names": series ID to a list parallel with its calendar, null or blank for the track's name; keyed by weekend
    private static Map<Long, Map<Integer, String>> raceNames(JsonObject body){
        Map<Long, List<Integer>> weekends = rounds(body);
        Map<Long, Map<Integer, String>> names = new LinkedHashMap<>();
        JsonObject given = body.getAsJsonObject("names");
        if(given == null)
            return names;
        for(String key : given.keySet()){
            long id = Long.parseLong(key);
            Map<Integer, String> rounds = new LinkedHashMap<>();
            JsonArray list = given.getAsJsonArray(key);
            for(int i = 0; i < list.size(); i++)
                if(!list.get(i).isJsonNull() && !list.get(i).getAsString().isBlank())
                    rounds.put(weekends.containsKey(id) ? weekends.get(id).get(i) : i + 1, list.get(i).getAsString());
            if(!rounds.isEmpty())
                names.put(id, rounds);
        }
        return names;
    }

    // "weekends": series ID to the week of each race, parallel with its calendar (missing: weeks 1, 2, 3...)
    private static Map<Long, List<Integer>> weekends(JsonObject body){
        Map<Long, List<Integer>> weekends = new LinkedHashMap<>();
        JsonObject given = body.getAsJsonObject("weekends");
        if(given != null)
            for(String key : given.keySet()){
                List<Integer> list = new ArrayList<>();
                given.getAsJsonArray(key).forEach(w -> list.add(w.getAsInt()));
                weekends.put(Long.parseLong(key), list);
            }
        return weekends;
    }

    // "lengths": series ID to a list parallel with its calendar, null for the series' own length;
    // keyed in the game by each race's weekend
    private static Map<Long, Map<Integer, io.rollingstart.RaceLength>> raceLengths(JsonObject body){
        Map<Long, List<Integer>> weekends = rounds(body);
        Map<Long, Map<Integer, io.rollingstart.RaceLength>> lengths = new LinkedHashMap<>();
        JsonObject given = body.getAsJsonObject("lengths");
        if(given == null)
            return lengths;
        for(String key : given.keySet()){
            Map<Integer, io.rollingstart.RaceLength> rounds = new LinkedHashMap<>();
            JsonArray list = given.getAsJsonArray(key);
            for(int i = 0; i < list.size(); i++)
                if(!list.get(i).isJsonNull()){
                    JsonObject length = list.get(i).getAsJsonObject();
                    rounds.put(weekends.containsKey(Long.parseLong(key)) ? weekends.get(Long.parseLong(key)).get(i) : i + 1, new io.rollingstart.RaceLength(io.rollingstart.RaceLength.Kind.valueOf(string(length, "kind")), (int) Math.round(number(length, "value"))));
                }
            if(!rounds.isEmpty())
                lengths.put(Long.parseLong(key), rounds);
        }
        return lengths;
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
            pyramids.add(Map.of("id", p.getID(), "name", p.getName(), "abbreviation", p.getAbbreviation(), "prestige", p.getPrestige()));
        view.put("pyramids", pyramids);
        List<Map<String, Object>> scoring = new ArrayList<>();
        for(io.rollingstart.ScoringSystem s : world.scoringSystems())
            scoring.add(Map.of("id", s.getId(), "name", s.getName(), "points", s.getRacePoints(), "pole", s.getPoleBonus(), "fastestLap", s.getFastestLapBonus(),
                "fastestLapCutoff", s.getFastestLapCutoff(), "stagePoints", s.getStagePoints(), "qualifyingPoints", s.getQualifyingPoints(),
                "ledLap", s.getLedLapBonus(), "mostLapsLed", s.getMostLapsLedBonus()));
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
            row.put("lengthKind", s.getRaceLength().kind().name());
            row.put("lengthValue", s.getRaceLength().value());
            row.put("stages", s.getStages());
            row.put("driversPerCar", s.getDriversPerCar());
            row.put("specPercent", s.getSpecShare().map(share -> (int) Math.round(share * 100)).orElse(null));   // null: not a spec series
            row.put("specLocked", s.isSpecLocked());
            row.put("electric", s.isElectric());
            row.put("womenOnly", s.isWomenOnly());
            row.put("pitStops", s.getTyres().isPresent());
            row.put("safetyCars", s.hasSafetyCars());
            row.put("tyreSupplier", s.getTyres().map(io.rollingstart.TyreSupply::supplier).orElse(null));
            row.put("twoTyreTypes", s.getTyres().filter(io.rollingstart.TyreSupply::twoTypes).isPresent());
            row.put("dryTyres", s.getTyres().map(io.rollingstart.TyreSupply::slicks).orElse(null));
            row.put("playoffs", s.getPlayoffs().orElse(null));
            row.put("hostSeriesId", s.getHostSeriesId().orElse(null));
            row.put("className", s.getClassName().orElse(null));
            row.put("paceOffsetPercent", Math.round(s.getPaceOffset() * 1000) / 10.0);
            row.put("teams", world.activeTeamsIn(s.getId()).size());
            row.put("discipline", world.discipline(s.getId()).name());   // 1.3: a class's is its series'
            series.add(row);
        }
        view.put("series", series);
        view.put("tyreSuppliers", io.rollingstart.engine.TyreEngine.suppliers(world).stream().map(t -> Map.of("name", t.supplier(), "dryTyres", t.slicks())).toList());   // 2.0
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
        view.put("canRename", setup || world.offseasonStep() == 4);
        view.put("canEditTracks", setup || world.offseasonStep() == 4);              // 1.3: layouts and removal
        view.put("canRenameTracks", setup || world.offseasonStep() == 4 || world.offseasonStep() == 5);
        view.put("setup", setup);
        view.put("canAddTeams", setup && world.drivers().isEmpty());
        boolean full = !world.allSeries().isEmpty() && world.allSeries().stream().allMatch(s -> world.activeTeamsIn(s.getId()).size() >= s.getMinTeams());
        view.put("canGenerateDrivers", setup && world.drivers().isEmpty() && full && !world.tracks().isEmpty());
        view.put("canStart", setup && !world.drivers().isEmpty());
        world.setupCalendarDraft().ifPresent(draft -> view.put("calendarDraft", JsonParser.parseString(draft)));   // 2.1
        view.put("canAddDrivers", (setup && !world.drivers().isEmpty()) || world.offseasonStep() == 4 || world.offseasonStep() == 5);
        view.put("driverAgeRange", List.of(io.rollingstart.engine.RookieGenerator.MIN_CUSTOM_AGE, io.rollingstart.engine.RookieGenerator.MAX_CUSTOM_AGE));
        view.put("minTeamsFloor", world.getRules().universe().minTeamsFloor());
        view.put("playoffPreset", io.rollingstart.PlayoffFormat.preset());
        return view;
    }

    private List<Map<String, Object>> tracks(){
        List<Map<String, Object>> rows = new ArrayList<>();
        for(Track main : game.requireWorld().tracks())
            if(!main.isLayout())
                for(Track t : game.requireWorld().layoutsOf(main.getId())){   // 1.4: each track followed by its layouts
                    Map<String, Object> row = new LinkedHashMap<>(Map.of("id", t.getId(), "name", t.getName(), "type", t.getTrackType().name(), "country", t.getCountry().name(), "lengthMetres", t.getLengthMetres(),
                        "used", game.requireWorld().trackUsed(t.getId()), "earlierNames", t.getEarlierNames().stream().map(io.rollingstart.EarlierName::name).toList(),
                        "discipline", t.getDiscipline().name()));
                    row.put("mainTrackId", t.isLayout() ? main.getId() : null);
                    row.put("rainPercent", Math.round(t.getRainChance() * 100));   // 2.0
                    row.put("layoutName", t.getLayoutName().orElse(null));
                    row.put("ownName", t.getOwnName());
                    rows.add(row);
                }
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

    // 1.3: CAR when missing (older pages, and a circuit for tracks)
    private static io.rollingstart.Discipline discipline(JsonObject body){
        return body.has("discipline") && !body.get("discipline").isJsonNull() ? io.rollingstart.Discipline.valueOf(body.get("discipline").getAsString()) : io.rollingstart.Discipline.CAR;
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
