package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.Gender;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.StartingMoney;
import io.rollingstart.Team;
import io.rollingstart.TeamSale;
import io.rollingstart.TeamSaleRules;
import io.rollingstart.World;
import io.rollingstart.engine.Legacy;
import io.rollingstart.engine.TeamMarket;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.1: teams sold from one organization to another
public class TeamSalesTest {
    @TempDir Path dir;
    private final List<Game> games = new ArrayList<>();

    @AfterEach void finishSaves() throws Exception {
        for(Game game : games)
            game.saves().flush();
    }
    private static Organization mine(World w){
        return w.playerOrganization().get();
    }
    // The player's organization, in the fourth offseason, rich enough for anything
    private Game rich() throws Exception {
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        game.organizationMode("Mine", null, new Game.NewOwner("Robin Vale", 40, Nationality.GBR, Gender.FEMALE, ManagementStyle.STINGY, StartingMoney.WEALTHY));
        World w = game.requireWorld();
        game.found(w.allSeries().stream().max(Comparator.comparingInt(Series::getTier)).get().getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        toAdditions(game);
        for(int i = 0; i < 3; i++){
            toSeason(game);
            toAdditions(game);
        }
        game.requireWorld().adjustBalance(mine(game.requireWorld()).getId(), 200_000_000);
        return game;
    }
    private static void toAdditions(Game game) throws Exception {
        game.finishSeason();
        World w = game.requireWorld();
        if(mine(w).getBalance() < 5_000_000)
            w.adjustBalance(mine(w).getId(), 5_000_000 - mine(w).getBalance());
        game.openVotes(w);
    }
    private static void toSeason(Game game) throws Exception {
        for(int i = 0; i < 60 && game.pause() != Game.Pause.IN_SEASON; i++)
            switch(game.pause()){
                case ADDITIONS -> game.finishAdditions();
                case NEW_TEAMS -> {
                    World w = game.requireWorld();
                    for(var planned : w.pendingNewTeams())
                        game.runner().nameTeam(w, planned, new io.rollingstart.engine.TeamGenerator(game.dice()).randomDetails(w, game.names()));
                    game.advance();
                }
                case CALENDARS -> { game.runner().confirmVoted(game.requireWorld()); }
                default -> game.carryOn();
            }
        assertEquals(Game.Pause.IN_SEASON, game.pause());
    }
    private static TeamMarket market(Game game){
        return new TeamMarket(game.dice(), game.names());
    }
    private World reload(Game game) throws Exception {
        game.autosave();
        game.saves().flush();
        game.load("Mine");
        return game.requireWorld();
    }

    @Test void buyingKeepsTheHistoryUnderTheOldNameAndOwner() throws Exception {
        Game game = rich();
        World w = game.requireWorld();
        List<TeamMarket.Asking> asking = TeamMarket.asking(w);
        assertFalse(asking.isEmpty());
        assertEquals(asking, TeamMarket.asking(w));   // looking again changes nothing
        TeamMarket.Asking wanted = asking.stream().filter(x -> !x.last()).reduce((x, y) -> y).orElse(null);
        if(wanted == null)
            return;   // only whole organizations this year; see below
        Team team = w.team(wanted.teamId());
        long old = team.getOrganizationId(), own = mine(w).getId(), money = mine(w).getBalance(), theirs = w.organization(old).getBalance();
        String name = team.getName();
        int next = w.upcomingYear(), closed = next - 1;
        List<SeatContract> contracts = w.contractsOfTeam(team.getId()).stream().filter(c -> !c.isTerminated()).toList();
        Map<Long, Legacy.Score> before = Legacy.all(w);

        assertThrows(IllegalArgumentException.class, () -> market(game).buy(w, team.getId(), " "));
        assertThrows(IllegalArgumentException.class, () -> market(game).buy(w, team.getId(), name));   // the name has to change
        TeamSale sale = market(game).buy(w, team.getId(), "Vale Two");
        assertEquals(new TeamSale(next, team.getId(), old, own, wanted.price()), sale);
        assertEquals(money - wanted.price(), mine(w).getBalance());
        assertEquals(theirs + wanted.price(), w.organization(old).getBalance());
        assertEquals("Vale Two", team.getName());
        assertEquals(name, team.getName(closed));
        assertEquals(old, team.getOrganizationId(closed));
        assertEquals(own, team.getOrganizationId(next));
        assertEquals(contracts, w.contractsOfTeam(team.getId()).stream().filter(c -> !c.isTerminated()).toList());   // the drivers come too
        assertEquals(before, Legacy.all(w));   // and what was won stays with the old owner
        assertThrows(IllegalStateException.class, () -> market(game).sell(w, team.getId()));   // not straight back

        World loaded = reload(game);
        Team same = loaded.team(team.getId());
        assertTrue(loaded.getTeamSales().contains(sale));
        assertEquals(w.getTeamSales(), loaded.getTeamSales());
        assertEquals(old, same.getOrganizationId(closed));
        assertEquals(name, same.getName(closed));
        Map<String, Object> view = BrowseViews.team(loaded, team.getId());
        List<?> eras = (List<?>) view.get("eras");
        assertEquals(2, eras.size());
        assertEquals(name, ((Map<?, ?>) eras.get(0)).get("name"));
        assertEquals(old, ((Map<?, ?>) ((Map<?, ?>) eras.get(0)).get("organization")).get("id"));
        assertEquals("Vale Two", ((Map<?, ?>) eras.get(1)).get("name"));
        assertEquals(1, ((List<?>) BrowseViews.organization(loaded, old).get("soldTeams")).size());
        toSeason(game);
        assertTrue(NewsViews.news(loaded, next).toString().contains("buys " + name));
        toAdditions(game);
        assertTrue(loaded.financesFor(own, next).get().teams().stream().anyMatch(t -> t.teamId() == team.getId()));
        assertTrue(loaded.financesFor(old, closed).get().teams().stream().anyMatch(t -> t.teamId() == team.getId()));
    }

    @Test void aBoughtTeamCanChangeItsNationalityThatOffseason() throws Exception {
        Game game = rich();
        World w = game.requireWorld();
        TeamMarket.Asking wanted = TeamMarket.asking(w).stream().filter(x -> !x.last()).reduce((x, y) -> y).orElse(null);
        if(wanted == null)
            return;   // only whole organizations this year
        Team team = w.team(wanted.teamId());
        Team founded = w.activeTeamsOf(mine(w).getId()).get(0);
        Nationality first = team.getNationality() == Nationality.ITA ? Nationality.FRA : Nationality.ITA;
        assertTrue(w.whyNotChangeTeamNationality(team.getId()).isPresent());   // not yours yet
        assertThrows(IllegalStateException.class, () -> w.changeTeamNationality(team.getId(), first));

        Nationality original = team.getNationality();
        int closed = w.upcomingYear() - 1;
        market(game).buy(w, team.getId(), "Vale Two", first);
        assertEquals(first, team.getNationality());
        w.changeTeamNationality(team.getId(), original);   // changing back forgets the change
        assertTrue(team.getEarlierNationalities().isEmpty());
        w.changeTeamNationality(team.getId(), first);
        w.changeTeamNationality(team.getId(), Nationality.GBR);   // and again, before the season: still one change
        assertEquals(Nationality.GBR, team.getNationality());
        assertEquals(List.of(new io.rollingstart.EarlierNationality(original, closed)), team.getEarlierNationalities());
        assertEquals(original, team.getNationality(closed));   // earlier seasons keep the old flag
        assertEquals(Nationality.GBR, team.getNationality(closed + 1));
        assertEquals(original.name(), BrowseViews.teamLink(w, team.getId(), closed).get("nationality"));
        assertTrue(w.whyNotChangeTeamNationality(founded.getId()).isPresent());   // founded, not bought
        assertThrows(IllegalStateException.class, () -> w.changeTeamNationality(founded.getId(), Nationality.FRA));
        assertTrue((Boolean) ((List<?>) ((Map<?, ?>) ((Map<?, ?>) PlayerViews.player(w).get("own")).get("trade")).get("selling")).stream()
            .map(r -> (Map<?, ?>) r).filter(r -> ((Number) r.get("id")).longValue() == team.getId()).findFirst().get().get("flagChangeable"));

        World loaded = reload(game);
        assertEquals(Nationality.GBR, loaded.team(team.getId()).getNationality());
        assertEquals(original, loaded.team(team.getId()).getNationality(closed));
        List<?> eras = (List<?>) BrowseViews.team(loaded, team.getId()).get("eras");
        assertEquals(original.name(), ((Map<?, ?>) eras.get(0)).get("nationality"));
        assertEquals("GBR", ((Map<?, ?>) eras.get(eras.size() - 1)).get("nationality"));
        toSeason(game);
        assertTrue(loaded.whyNotChangeTeamNationality(team.getId()).isPresent());   // only until the season starts
        assertThrows(IllegalStateException.class, () -> loaded.changeTeamNationality(team.getId(), Nationality.FRA));
    }

    @Test void sellingTheOnlyTeamClosesTheOrganization() throws Exception {
        Game game = rich();
        World w = game.requireWorld();
        TeamMarket.Asking wanted = TeamMarket.asking(w).stream().filter(TeamMarket.Asking::last).findFirst().orElse(null);
        if(wanted == null)
            return;   // nobody this year
        Organization seller = w.organization(w.team(wanted.teamId()).getOrganizationId());
        long balance = seller.getBalance();
        var owner = w.owners().owner(w.owners().currentOf(seller.getId()).get().ownerId());
        long fortune = owner.getFortune();
        market(game).buy(w, wanted.teamId(), "Vale Two");
        assertFalse(seller.isActive());
        assertEquals(0, seller.getBalance());
        assertEquals(fortune + balance + wanted.price(), owner.getFortune());
        assertTrue(w.owners().currentOf(seller.getId()).isEmpty());
        assertTrue(w.team(wanted.teamId()).getStatus() == io.rollingstart.TeamStatus.ACTIVE);
        World loaded = reload(game);
        BrowseViews.organization(loaded, seller.getId());
        toSeason(game);
        toAdditions(game);
        assertEquals(2, loaded.activeTeamsOf(mine(loaded).getId()).size());
    }

    @Test void sellingATeam() throws Exception {
        Game game = rich();
        World w = game.requireWorld();
        Team first = w.activeTeamsOf(mine(w).getId()).get(0);
        assertTrue(TeamMarket.whyNotSell(w, first).get().contains("only team"));
        TeamMarket.Asking cheap = TeamMarket.asking(w).get(0);
        market(game).buy(w, cheap.teamId(), "Vale Two");
        // now there are two, the first has raced three seasons
        var bidder = TeamMarket.bidder(w, first);
        assertEquals(bidder, TeamMarket.bidder(w, first));
        if(bidder.isEmpty())
            return;   // nobody this year
        long money = mine(w).getBalance();
        int organizations = w.organizations().size();
        TeamSale sale = market(game).sell(w, first.getId());
        assertEquals(money + bidder.get().price(), mine(w).getBalance());
        assertNotEquals("Vale Racing", first.getName());
        assertEquals("Vale Racing", first.getName(w.upcomingYear() - 1));
        assertFalse(w.isPlayers(first.getOrganizationId()));
        assertEquals(organizations + (bidder.get().organizationId() == null ? 1 : 0), w.organizations().size());
        assertTrue(w.owners().currentOf(sale.toOrganizationId()).isPresent());
        assertEquals(1, w.activeTeamsOf(mine(w).getId()).size());
        assertEquals(Nationality.GBR, first.getNationality(w.upcomingYear() - 1));   // 2.1: the flag it raced under stays in its past
        if(bidder.get().organizationId() != null)   // 2.1: and it takes the flag of the team whose name it took
            w.activeTeamsOf(sale.toOrganizationId()).stream().filter(t -> t.getId() != first.getId() && t.getName().equals(first.getName()))
                .forEach(t -> assertEquals(t.getNationality(), first.getNationality()));
        toSeason(game);
        toAdditions(game);
        PlayerViews.player(game.requireWorld());
    }

    // Trades between computer organizations: every season's money adds up, and everyone keeps a team
    @Test void computerOrganizationsTrade() throws Exception {
        var dice = new io.rollingstart.RandomDiceRoller(new java.util.Random(3));
        TeamSaleRules d = TeamSaleRules.defaults();
        var names = new io.rollingstart.engine.NameGenerator();
        World w = io.rollingstart.engine.QuickStart.create(io.rollingstart.Rules.defaults().with(new TeamSaleRules(0.5, d.strength(), d.least(), d.most(), 1, 0.5, 0.5, 1, d.debtPrice(), d.troublePrice(),
            0, 3, d.askChance(), d.lastAskChance(), d.askLeast(), d.askMost(), d.buyerChance(), d.offerSpread(), d.newcomerChance())), 2026, dice, names);
        var seasons = new io.rollingstart.engine.SeasonRunner(dice);
        var runner = new io.rollingstart.engine.OffseasonRunner(dice, names);
        var teams = new io.rollingstart.engine.TeamGenerator(dice);
        for(int i = 0; i < 12; i++){
            seasons.finishSeason(w);
            var pause = runner.advance(w);
            for(int guard = 0; pause != io.rollingstart.engine.OffseasonRunner.Pause.SEASON_STARTED; guard++){
                assertTrue(guard < 60);
                pause = switch(pause){
                    case ADDITIONS -> runner.finishAdditions(w);
                    case NEW_TEAMS -> {
                        for(var planned : w.pendingNewTeams())
                            runner.nameTeam(w, planned, teams.randomDetails(w, names));
                        yield runner.advance(w);
                    }
                    case CALENDARS -> runner.confirmVoted(w);
                    default -> runner.advance(w);
                };
            }
        }
        assertFalse(w.getTeamSales().isEmpty());
        for(Organization o : w.organizations()){
            if(o.isActive())
                assertFalse(w.activeTeamsOf(o.getId()).isEmpty());
            BrowseViews.organization(w, o.getId());
        }
        for(TeamSale s : w.getTeamSales()){
            Team t = w.team(s.teamId());
            assertEquals(s.fromOrganizationId(), t.getOrganizationId(s.season() - 1));
            assertEquals(s.toOrganizationId(), t.getOrganizationId(s.season()));
            assertNotEquals(t.getName(s.season() - 1), t.getName(s.season()));
            for(Team twin : w.teamsOf(s.toOrganizationId()))   // 2.1: a borrowed name brings its flag
                if(twin.getId() != t.getId() && twin.getName(s.season()).equals(t.getName(s.season())) && twin.getOrganizationId(s.season()) == s.toOrganizationId())
                    assertEquals(twin.getNationality(s.season()), t.getNationality(s.season()));
            assertTrue(w.financesFor(s.fromOrganizationId(), s.season() - 1).get().teams().stream().anyMatch(x -> x.teamId() == s.teamId()));
            BrowseViews.team(w, s.teamId());
        }
        w.owners().all().forEach(o -> OwnerViews.owner(w, o.getId()));
    }
}
