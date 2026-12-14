package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.DiceRoller;
import io.rollingstart.Gender;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.Owner;
import io.rollingstart.Ownership;
import io.rollingstart.SaleOffer;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.StartingMoney;
import io.rollingstart.World;
import io.rollingstart.engine.Legacy;
import io.rollingstart.engine.OwnerEngine;
import io.rollingstart.engine.Succession;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0: selling an organization, retiring, heirs and new owners
public class SuccessionTest {
    @TempDir Path dir;
    private final List<Game> games = new ArrayList<>();

    @AfterEach void finishSaves() throws Exception {
        for(Game game : games)
            game.saves().flush();
    }
    private static Series lowest(World w){
        return w.allSeries().stream().max(Comparator.comparingInt(Series::getTier)).get();
    }
    private static Owner you(World w){
        return w.owners().owner(w.requirePlayer().getOwnerId());
    }
    private static Organization mine(World w){
        return w.playerOrganization().get();
    }
    private Game founded(int age) throws Exception {
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        game.organizationMode("Mine", null, new Game.NewOwner("Robin Vale", age, Nationality.GBR, Gender.FEMALE, ManagementStyle.STINGY, StartingMoney.WEALTHY));
        game.found(lowest(game.requireWorld()).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        return game;
    }
    // Their first offseason, out of debt
    private Game offseason(int age) throws Exception {
        Game game = founded(age);
        next(game);
        return game;
    }
    private static void next(Game game) throws Exception {
        game.finishSeason();
        World w = game.requireWorld();
        if(w.playerOrganization().isPresent() && mine(w).getBalance() < 0)
            w.adjustBalance(mine(w).getId(), 1_000_000 - mine(w).getBalance());
        game.openVotes(w);
    }
    private static Succession succession(Game game){
        return new Succession(game.dice(), game.names());
    }
    // A buyer always comes (0), or never (1)
    private static Succession certain(Game game, double fraction){
        return new Succession(new DiceRoller(){
            public int roll(int sides){ return game.dice().roll(sides); }
            public double fraction(){ return fraction; }
        }, game.names());
    }
    private World reload(Game game) throws Exception {
        game.autosave();
        game.saves().flush();
        game.load("Mine");
        return game.requireWorld();
    }

    @Test void sellingPaysTheUsualPrice() throws Exception {
        Game game = founded(40);
        assertThrows(IllegalStateException.class, () -> succession(game).findBuyer(game.requireWorld()));   // not mid-season
        next(game);
        World w = game.requireWorld();
        if(Succession.offer(w).isPresent())   // somebody came by themselves
            return;
        assertThrows(IllegalStateException.class, () -> succession(game).sell(w));
        long id = mine(w).getId(), before = you(w).getFortune(), price = OwnerEngine.salePrice(w, mine(w));
        assertEquals(price, certain(game, 0).findBuyer(w).price());
        assertThrows(IllegalStateException.class, () -> succession(game).findBuyer(w));   // once a year
        World loaded = reload(game);
        assertEquals(price, PlayerViews.player(loaded).get("sale") instanceof Map<?, ?> m ? m.get("offer") : null);
        succession(game).sell(loaded);
        assertEquals(before + price, you(loaded).getFortune());
        assertTrue(loaded.playerOrganization().isEmpty());
        assertFalse(loaded.requirePlayer().isRetired());
        assertNotEquals(you(loaded).getId(), loaded.owners().currentOf(id).get().ownerId());
        assertTrue((boolean) PlayerViews.player(loaded).get("mayFound"));
        game.found(lowest(loaded).getId(), "Vale Again", "Vale Again", Nationality.GBR);   // straight away
        assertEquals("Vale Again", mine(loaded).getName());
        assertTrue(Succession.whyNotSell(loaded).isPresent());   // only just taken over
        game.finishAdditions();
        next(game);
        assertEquals(2, loaded.owners().ownershipsOf(you(loaded).getId()).size());
        assertEquals(2, Legacy.all(loaded).get(you(loaded).getId()).seasons());
    }

    @Test void sometimesNobodyComes() throws Exception {
        Game game = offseason(40);
        World w = game.requireWorld();
        if(Succession.offer(w).isPresent())
            return;
        assertNull(certain(game, 0.95).findBuyer(w).price());
        assertThrows(IllegalStateException.class, () -> succession(game).sell(w));
        World loaded = reload(game);
        assertThrows(IllegalStateException.class, () -> certain(game, 0).findBuyer(loaded));
        game.finishAdditions();
        next(game);
        assertTrue(Succession.offer(loaded).isEmpty() || Succession.offer(loaded).get().unasked());   // last year's is forgotten
    }

    @Test void aDebtIsPaidOff() throws Exception {
        Game game = offseason(40);
        World w = game.requireWorld();
        long id = mine(w).getId();
        w.adjustBalance(id, -mine(w).getBalance() - 2 * w.organizationDebtThreshold(id));
        assertEquals(Game.Pause.TROUBLE, game.pause());
        if(Succession.offer(w).isEmpty())
            assertTrue(certain(game, 0.3).findBuyer(w).price() > 0);
        succession(game).sell(w);
        assertEquals(0, w.organization(id).getBalance());
        assertEquals(Ownership.End.SOLD_IN_DEBT, w.owners().ownershipsOf(you(w).getId()).get(0).ended());
        assertEquals(Game.Pause.ADDITIONS, game.pause());
        game.finishAdditions();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
    }

    @Test void unaskedOffersCanBeIgnored() throws Exception {
        Game game = offseason(40);
        World w = game.requireWorld();
        long usual = OwnerEngine.salePrice(w, mine(w));
        w.recordSaleOffer(new SaleOffer(w.upcomingYear(), mine(w).getId(), Math.round(usual * 1.1), true));
        assertEquals(Math.round(usual * 1.1), Succession.worth(w, Succession.offer(w).get()));
        w.adjustBalance(mine(w).getId(), -mine(w).getBalance());   // emptying it first doesn't keep the price
        assertTrue(Succession.worth(w, Succession.offer(w).get()) < usual);
        game.finishAdditions();
        assertTrue(w.playerOrganization().isPresent());
        assertTrue(Succession.offer(w).isEmpty());
    }

    @Test void anHeirKeepsEverything() throws Exception {
        Game game = offseason(50);
        World w = game.requireWorld();
        w.runArea(StaffArea.SPENDING, true);
        long first = you(w).getId(), id = mine(w).getId(), money = you(w).getFortune(), balance = mine(w).getBalance();
        assertEquals(List.of(18, 33), java.util.Arrays.stream(Succession.heirAges(w).get()).boxed().toList());
        assertThrows(IllegalArgumentException.class, () -> succession(game).toHeir(w, "Alex Vale", 34, Gender.MALE, ManagementStyle.NEUTRAL));
        assertThrows(IllegalArgumentException.class, () -> succession(game).toHeir(w, " ", 20, Gender.MALE, ManagementStyle.NEUTRAL));
        assertEquals(first, you(w).getId());
        succession(game).toHeir(w, "Alex Vale", 33, Gender.MALE, ManagementStyle.NEUTRAL);
        World loaded = reload(game);
        assertEquals("Alex Vale", you(loaded).getName());
        assertEquals(first, you(loaded).getParentId().get());
        assertEquals(money, you(loaded).getFortune());
        assertEquals(id, mine(loaded).getId());
        assertEquals(balance, mine(loaded).getBalance());
        assertEquals(ManagementStyle.NEUTRAL, mine(loaded).getManagementStyle());
        assertEquals(List.of(first), loaded.requirePlayer().getEarlierOwners());
        assertTrue(loaded.requirePlayer().runs(StaffArea.SPENDING));
        assertTrue(Succession.whyNotRetire(loaded).isPresent());   // not twice in a year
        game.finishAdditions();
        while(game.pause() != Game.Pause.IN_SEASON)   // the spending stops
            game.carryOn();
        assertEquals(1, Legacy.all(loaded).get(first).seasons());
        assertEquals(0, Legacy.all(loaded).get(you(loaded).getId()).seasons());
    }

    @Test void theFamilyAddsUp() throws Exception {
        Game game = offseason(60);
        World w = game.requireWorld();
        long first = you(w).getId();
        succession(game).toHeir(w, "Alex Vale", 40, Gender.MALE, ManagementStyle.NEUTRAL);
        game.finishAdditions();
        next(game);
        succession(game).toHeir(w, "Sam Vale", 22, Gender.FEMALE, ManagementStyle.NEUTRAL);
        for(long id : new long[]{first, you(w).getId()}){
            Map<String, Object> family = OwnerViews.family(w, id);
            assertEquals("Vale", family.get("surname"));
            assertEquals(List.of(1, 2, 3), ((List<?>) family.get("owners")).stream().map(o -> ((Map<?, ?>) o).get("generation")).toList());
            assertEquals(2, family.get("seasons"));
        }
        OwnerViews.legacy(w, first);
        OwnerViews.owners(w);
        OwnerViews.owner(w, first);
    }

    @Test void aNewOwnerStartsWithModestMoney() throws Exception {
        Game game = offseason(40);
        World w = game.requireWorld();
        long first = you(w).getId(), id = mine(w).getId();
        succession(game).toNewOwner(w, "Kim Stone", 30, Nationality.USA, Gender.MALE, ManagementStyle.STINGY);
        assertEquals("Kim Stone", you(w).getName());
        assertTrue(w.playerOrganization().isEmpty());
        assertTrue(you(w).getParentId().isEmpty());
        assertNotEquals(first, w.owners().currentOf(id).get().ownerId());
        assertEquals(Ownership.End.RETIRED, w.owners().ownershipsOf(first).get(0).ended());
        game.found(lowest(w).getId(), "Stone", "Stone", Nationality.USA);   // modest money still founds one
        game.finishAdditions();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
    }

    @Test void stoppingAndComingBack() throws Exception {
        Game game = offseason(40);
        World w = game.requireWorld();
        succession(game).stop(w);
        assertTrue(w.requirePlayer().isRetired());
        assertTrue(w.playerOrganization().isEmpty());
        game.finishAdditions();
        assertThrows(IllegalStateException.class, () -> succession(game).toNewOwner(w, "Kim Stone", 30, Nationality.USA, Gender.MALE, ManagementStyle.STINGY));
        next(game);
        assertThrows(IllegalStateException.class, () -> succession(game).toHeir(w, "Alex Vale", 18, Gender.MALE, ManagementStyle.STINGY));
        succession(game).toNewOwner(w, "Kim Stone", 30, Nationality.USA, Gender.MALE, ManagementStyle.STINGY);
        assertFalse(w.requirePlayer().isRetired());
        assertTrue((boolean) PlayerViews.player(w).get("mayFound"));
    }

    @Test void somebodyTakesOverAt85() throws Exception {
        Game game = founded(84);
        next(game);
        World w = game.requireWorld();
        assertTrue(Succession.mustRetire(w));
        assertThrows(IllegalStateException.class, game::finishAdditions);
        assertEquals(40, Succession.heirAges(w).get()[1]);
        succession(game).toHeir(w, "Alex Vale", 40, Gender.MALE, ManagementStyle.STINGY);
        assertFalse(Succession.mustRetire(w));
        game.finishAdditions();
        assertEquals("Vale Motorsport", mine(w).getName());
    }
}
