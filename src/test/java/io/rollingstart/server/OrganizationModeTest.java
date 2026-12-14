package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.Gender;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.Owner;
import io.rollingstart.Series;
import io.rollingstart.StartingMoney;
import io.rollingstart.Team;
import io.rollingstart.World;
import io.rollingstart.engine.PlayerEngine;
import io.rollingstart.engine.TeamGenerator;
import io.rollingstart.engine.TrackGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0: careers as an owner, from founding to losing the last team
public class OrganizationModeTest {
    @TempDir Path dir;
    private final List<Game> games = new ArrayList<>();

    private Game game(){
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        return game;
    }
    @AfterEach void finishSaves() throws Exception {
        for(Game game : games)
            game.saves().flush();
    }

    private static Game.NewOwner owner(int age, StartingMoney money){
        return new Game.NewOwner("Robin Vale", age, Nationality.GBR, Gender.FEMALE, ManagementStyle.STINGY, money);
    }
    private static Series lowest(World w){
        return w.allSeries().stream().max(Comparator.comparingInt(Series::getTier)).get();
    }
    private static Owner you(World w){
        return w.owners().owner(w.requirePlayer().getOwnerId());
    }
    // A Quick Start with Vale Motorsport in its lowest series
    private Game founded(StartingMoney money) throws Exception {
        Game game = game();
        game.organizationMode("Mine", null, owner(40, money));
        game.found(lowest(game.requireWorld()).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        return game;
    }
    private static void owe(World w, long debt){
        Organization o = w.playerOrganization().get();
        w.adjustBalance(o.getId(), -debt - o.getBalance());
    }
    private static void loseEverything(World w){
        owe(w, 50_000_000);
        for(Team t : w.activeTeamsOf(w.playerOrganization().get().getId()))
            w.foldTeam(t.getId());
    }

    @Test void foundingStartsTheFirstSeason() throws Exception {
        Game game = game();
        game.organizationMode("Mine", null, owner(40, StartingMoney.COMFORTABLE));
        World w = game.requireWorld();
        assertEquals(Game.Pause.SETUP, game.pause());
        assertTrue(w.drivers().isEmpty());
        long before = you(w).getFortune(), cost = TeamGenerator.startingBalance(w, lowest(w).getId());
        game.found(lowest(w).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        assertEquals(Game.Pause.IN_SEASON, game.pause());
        Organization mine = w.playerOrganization().get();
        assertEquals("Vale Motorsport", mine.getName());
        assertEquals(ManagementStyle.STINGY, mine.getManagementStyle());
        assertEquals(before - cost, you(w).getFortune());
        assertEquals(1, w.activeTeamsOf(mine.getId()).size());
        assertTrue(w.organizations().stream().filter(Organization::isActive).allMatch(o -> w.owners().currentOf(o.getId()).isPresent()));
        assertThrows(IllegalStateException.class, () -> game.found(lowest(w).getId(), "Again", "Again", Nationality.GBR));
    }

    @Test void everyStartingAmountCanFoundSomewhere() throws Exception {
        long last = 0;
        for(StartingMoney money : StartingMoney.values()){
            Game game = game();
            game.organizationMode("Start " + money, null, owner(30, money));
            World w = game.requireWorld();
            long fortune = you(w).getFortune();
            assertTrue(fortune > last);
            last = fortune;
            assertTrue(fortune >= TeamGenerator.startingBalance(w, lowest(w).getId()));
        }
    }

    @Test void seasonsNeedNoCommissioner() throws Exception {
        Game game = founded(StartingMoney.WEALTHY);
        World w = game.requireWorld();
        for(int season = 0; season < 6; season++){
            game.finishSeason();
            while(game.pause() == Game.Pause.TROUBLE){
                assertThrows(IllegalStateException.class, game::finishAdditions);
                w.foldTeam(w.activeTeamsOf(w.playerOrganization().get().getId()).get(0).getId());
            }
            assertEquals(Game.Pause.ADDITIONS, game.pause());
            PlayerViews.player(w);
            game.finishAdditions();
            assertEquals(Game.Pause.IN_SEASON, game.pause());
            PlayerViews.player(w);
            PlayerViews.summary(w);
            int year = w.currentSeason().get().getYear();
            for(Series s : w.allSeries())
                assertFalse(w.currentSeason().get().getCalendars().get(s.getId()).isEmpty(), s.getName() + " " + year);
        }
    }

    @Test void aSaveIsCopiedNotChanged() throws Exception {
        Game game = game();
        game.quickStart("Original");
        game.finishSeason();
        game.saves().flush();
        Path file = Files.list(dir).filter(p -> p.getFileName().toString().equals("Original" + SaveManager.EXTENSION)).findFirst().get();
        byte[] before = Files.readAllBytes(file);
        game.organizationMode("Mine", "Original", owner(40, StartingMoney.MODEST));
        game.found(lowest(game.requireWorld()).getId(), "Vale Motorsport", "Vale Racing", Nationality.ITA);
        game.finishAdditions();
        game.saves().flush();
        org.junit.jupiter.api.Assertions.assertArrayEquals(before, Files.readAllBytes(file));
        game.load("Original");
        assertTrue(game.requireWorld().player().isEmpty());
        game.load("Mine");
        assertEquals("Vale Motorsport", game.requireWorld().playerOrganization().get().getName());
        assertThrows(IllegalArgumentException.class, () -> game.organizationMode("Mine", "Original", owner(40, StartingMoney.MODEST)));
    }

    @Test void joiningMidSeasonWaitsForTheOffseason() throws Exception {
        Game game = game();
        game.quickStart("Original");
        game.saves().flush();
        game.organizationMode("Mine", "Original", owner(40, StartingMoney.COMFORTABLE));
        World w = game.requireWorld();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
        assertEquals(false, PlayerViews.player(w).get("mayFound"));
        assertThrows(IllegalStateException.class, () -> game.found(lowest(w).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR));
        game.finishSeason();
        assertEquals(true, PlayerViews.player(w).get("mayFound"));
        game.found(lowest(w).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        game.finishAdditions();
        Team team = w.activeTeamsOf(w.playerOrganization().get().getId()).get(0);
        assertFalse(w.raceDriversOf(team.getId(), w.currentSeason().get().getYear(), BrowseViews.currentRound(w)).isEmpty());
    }

    @Test void debtWaitsForYou() throws Exception {
        Game game = founded(StartingMoney.WEALTHY);
        World w = game.requireWorld();
        game.finishSeason();
        long mine = w.playerOrganization().get().getId(), limit = w.organizationDebtThreshold(mine);
        owe(w, limit);
        assertEquals(Game.Pause.ADDITIONS, game.pause());   // at the limit, not past it
        owe(w, limit + 5);
        assertEquals(Game.Pause.TROUBLE, game.pause());
        assertThrows(IllegalStateException.class, game::finishAdditions);
        assertThrows(RuntimeException.class, () -> w.owners().takeOut(mine, 1));
        w.owners().putIn(mine, 5);
        assertEquals(Game.Pause.ADDITIONS, game.pause());
        game.finishAdditions();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
    }

    @Test void losingTheLastTeamLeavesFourWays() throws Exception {
        Game game = founded(StartingMoney.WEALTHY);
        World w = game.requireWorld();
        game.finishSeason();
        loseEverything(w);
        assertTrue(w.playerOrganization().isEmpty());
        Map<String, Object> view = PlayerViews.player(w);
        assertEquals(true, view.get("mayFound"));
        assertEquals(true, view.get("pastOrganizations"));
        List<PlayerEngine.Offer> offers = PlayerEngine.offers(w);
        assertFalse(offers.isEmpty());

        // Buying one: the price is paid, and their old owner has gone
        PlayerEngine.Offer offer = offers.stream().filter(o -> o.price() > 0 && o.price() <= you(w).getFortune()).findFirst().orElse(offers.get(0));
        long before = you(w).getFortune();
        new PlayerEngine(game.dice()).take(w, offer.organizationId());
        assertEquals(before - offer.price(), you(w).getFortune());
        assertTrue(w.isPlayers(offer.organizationId()));
        game.finishAdditions();
        game.finishSeason();
        assertTrue(w.owners().ownershipsOf(you(w).getId()).size() == 2);
    }

    @Test void somebodyTakesABrokeOwnerIn() throws Exception {
        Game game = founded(StartingMoney.MODEST);
        World w = game.requireWorld();
        game.finishSeason();
        w.owners().putIn(w.playerOrganization().get().getId(), you(w).getFortune());
        loseEverything(w);
        assertEquals(0, you(w).getFortune());
        PlayerEngine.Offer free = PlayerEngine.offers(w).get(0);
        assertEquals(0, free.price());
        new PlayerEngine(game.dice()).take(w, free.organizationId());
        assertTrue(w.isPlayers(free.organizationId()));
    }

    @Test void retiredOwnersCanWatch() throws Exception {
        Game game = founded(StartingMoney.MODEST);
        World w = game.requireWorld();
        assertThrows(IllegalStateException.class, w::retirePlayer);   // not while they own one
        game.finishSeason();
        loseEverything(w);
        w.retirePlayer();
        assertEquals(false, PlayerViews.player(w).get("mayFound"));
        game.finishAdditions();
        game.finishSeason();
        assertThrows(IllegalStateException.class, () -> game.found(lowest(w).getId(), "Back", "Back", Nationality.GBR));
        game.saves().flush();
        game.load("Mine");
        assertTrue(game.requireWorld().requirePlayer().isRetired());
    }

    @Test void gradesRunFromRedToGold() throws Exception {
        Game game = founded(StartingMoney.COMFORTABLE);
        World w = game.requireWorld();
        long mine = w.playerOrganization().get().getId();
        double ownError = 0, otherError = 0;
        int own = 0, other = 0;
        for(Driver d : w.drivers()){
            if(d.getStatus() == DriverStatus.RETIRED)
                continue;
            PlayerEngine.Scouting s = PlayerEngine.scout(w, d);
            assertEquals(s, PlayerEngine.scout(w, d));   // looking twice tells nothing new
            assertTrue(s.now() >= 1 && s.now() <= 20 && s.potential() >= s.now() && s.potential() <= 20);
            double error = Math.abs(s.now() - ((d.getRating() - 0.5) / 0.1 + 0.5));
            if(s.now() == 1 || s.now() == 20)
                continue;
            if(s.own()){ ownError = Math.max(ownError, error); own++; } else { otherError = Math.max(otherError, error); other++; }
        }
        assertTrue(own > 0 && other > 50, own + " own, " + other + " others");
        assertTrue(ownError <= 0.81 && otherError <= 1.71, ownError + " " + otherError);
        assertTrue(w.activeTeamsOf(mine).stream().flatMap(t -> w.raceDriversOf(t.getId(), w.currentSeason().get().getYear(), BrowseViews.currentRound(w)).stream()).allMatch(d -> PlayerEngine.scout(w, w.driver(d)).own()));
    }

    @Test void commissionersSeeNoStars() throws Exception {
        Game game = game();
        game.quickStart("Plain");
        assertNull(PlayerViews.stars(game.requireWorld(), game.requireWorld().drivers().iterator().next()));
        assertNull(PlayerViews.summary(game.requireWorld()));
    }

    @Test void randomTracksAreAdded() throws Exception {
        Game game = founded(StartingMoney.COMFORTABLE);
        World w = game.requireWorld();
        game.finishSeason();   // tracks come between seasons
        int before = w.tracks().size();
        TrackGenerator.add(w, 20, game.dice(), game.names());
        assertEquals(before + 20, w.tracks().size());
        assertEquals(w.tracks().size(), w.tracks().stream().map(t -> t.getName()).distinct().count());
        assertThrows(IllegalArgumentException.class, () -> TrackGenerator.add(w, 21, game.dice(), game.names()));
        assertThrows(IllegalArgumentException.class, () -> TrackGenerator.add(w, 0, game.dice(), game.names()));
    }

    private void buildSeries(World w){
        var pyramid = w.addPyramid("Mine", 1);
        var points = w.addScoringSystem("Points", List.of(10, 6, 3, 1), 0, 0, 10);
        for(int tier = 1; tier <= 2; tier++){
            Series s = w.addSeries("Tier " + tier, pyramid.getID(), tier, 2, 3, 6, points.getId(), io.rollingstart.RaceLength.distanceKm(200));
            new TeamGenerator(games.get(0).dice()).randomStartingTeams(w, s.getId(), 3, games.get(0).names());
        }
        w.addTrack("Track", Nationality.GBR, io.rollingstart.TrackType.ROAD, 5000);
    }

    @Test void aUniverseYouBuildYourself() throws Exception {
        Game game = game();
        game.buildOrganizationMode("Built", 2030, owner(40, StartingMoney.COMFORTABLE));
        World w = game.requireWorld();
        assertEquals(40, you(w).ageIn(2030));
        assertEquals(0L, PlayerViews.summary(w).get("money"));   // no series yet, so nothing costs anything
        buildSeries(w);
        long promised = PlayerEngine.money(w);
        assertEquals(PlayerEngine.startingMoney(w, StartingMoney.COMFORTABLE), promised);

        game.autosave();   // the promise survives a save
        game.saves().flush();
        game.load("Built");
        World loaded = game.requireWorld();
        assertEquals(promised, PlayerEngine.money(loaded));
        game.found(lowest(loaded).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        assertEquals(Game.Pause.SETUP, game.pause());   // the rest of the setup is theirs to finish
        long cost = loaded.playerOrganization().get().getBalance();
        assertEquals(promised - cost, you(loaded).getFortune());

        // Removing the team gives the money back, and they can found again
        loaded.removeStartingTeam(loaded.activeTeamsOf(loaded.playerOrganization().get().getId()).get(0).getId());
        assertTrue(loaded.playerOrganization().isEmpty());
        assertEquals(promised, PlayerEngine.money(loaded));
        game.found(lowest(loaded).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        // ...and removing somebody else's renumbers without losing theirs
        loaded.removeStartingTeam(0);
        assertEquals("Vale Motorsport", loaded.playerOrganization().get().getName());
    }

    @Test void anUnfinishedUniverseCanBeCopied() throws Exception {
        Game game = game();
        game.newUniverse("Draft", 2030);
        buildSeries(game.requireWorld());
        game.autosave();
        game.saves().flush();
        game.organizationMode("Mine", "Draft", owner(40, StartingMoney.MODEST));
        assertTrue(PlayerEngine.money(game.requireWorld()) > 0);
        game.found(lowest(game.requireWorld()).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        assertEquals(Game.Pause.SETUP, game.pause());
    }
}
