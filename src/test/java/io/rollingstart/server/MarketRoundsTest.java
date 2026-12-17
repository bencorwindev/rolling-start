package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.Buyout;
import io.rollingstart.ContractEndReason;
import io.rollingstart.ContractType;
import io.rollingstart.DriverMarket;
import io.rollingstart.Gender;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.PastOffer;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.StartingMoney;
import io.rollingstart.Team;
import io.rollingstart.World;
import io.rollingstart.engine.FinanceEngine;
import io.rollingstart.engine.MarketRounds;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0, Organization mode: the driver market in rounds, and buyouts
public class MarketRoundsTest {
    @TempDir Path dir;
    private final List<Game> games = new ArrayList<>();

    // Vale Motorsport in the top series or the lowest, running only the driver market
    private Game start(boolean top) throws Exception {
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        game.organizationMode("Mine" + games.size(), null, new Game.NewOwner("Robin Vale", 40, Nationality.GBR, Gender.FEMALE, ManagementStyle.NEUTRAL, StartingMoney.WEALTHY));
        World w = game.requireWorld();
        Comparator<Series> tier = Comparator.comparingInt(Series::getTier);
        game.found(w.allSeries().stream().min(top ? tier : tier.reversed()).get().getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        w.adjustBalance(own(w), 50_000_000);
        w.runArea(StaffArea.MARKET, true);
        return game;
    }
    private static void toMarket(Game game) throws Exception {
        if(game.pause() == Game.Pause.IN_SEASON){
            World w = game.requireWorld();
            w.adjustBalance(own(w), Math.max(0, 5_000_000 - w.playerOrganization().get().getBalance()));
            game.finishSeason();
        }
        if(game.pause() == Game.Pause.ADDITIONS)
            game.finishAdditions();
        assertEquals(Game.Pause.MARKET, game.pause());
    }
    @AfterEach void finishSaves() throws Exception {
        for(Game game : games)
            game.saves().flush();
    }
    private static long own(World w){
        return w.playerOrganization().get().getId();
    }
    private static Team team(World w){
        return w.activeTeamsOf(own(w)).get(0);
    }
    private static long money(World w){
        return w.organizations().stream().mapToLong(Organization::getBalance).sum();
    }

    @Test void aNewTeamsContractsEndInTurn() throws Exception {
        World w = start(false).requireWorld();
        assertEquals(List.of(1, 2), w.raceDriversOf(team(w).getId(), w.getFirstYear(), 1).stream().map(d -> w.raceContractOf(d, w.getFirstYear(), 1).get().lengthInSeasons()).sorted().toList());
    }

    @Test void fiveRoundsThenReserves() throws Exception {
        Game game = start(true);
        toMarket(game);
        while(MarketRounds.reservePlaces(game.requireWorld()).isEmpty()){   // the staff may have kept two reserves
            while(game.pause() != Game.Pause.IN_SEASON)
                game.carryOn();
            toMarket(game);
        }
        for(int round = 1; round <= 5; round++){
            assertEquals(Game.Pause.MARKET, game.pause());
            assertEquals(round, game.requireWorld().driverMarket().get().round());
            assertEquals(round, DecisionViews.market(game.requireWorld(), game.dice()).get("round"));
            if(round == 3){   // a save in the middle carries on the same
                DriverMarket before = game.requireWorld().driverMarket().get();
                game.saves().flush();
                game.load("Mine1");
                assertEquals(before, game.requireWorld().driverMarket().get());
            }
            game.carryOn();
        }
        World w = game.requireWorld();
        if(MarketRounds.fillingSeats(w))
            game.carryOn();   // left to the staff
        assertEquals(Game.Pause.RESERVES, game.pause());
        w.teams().stream().filter(t -> t.getStatus() == io.rollingstart.TeamStatus.ACTIVE).forEach(t -> assertEquals(0, w.openRaceSeats(t.getId())));
        MarketRounds rounds = new MarketRounds(game.dice());
        assertThrows(IllegalStateException.class, () -> rounds.withdraw(w, 0));
        @SuppressWarnings("unchecked") List<Map<String, Object>> reserves = (List<Map<String, Object>>) DecisionViews.market(w, game.dice()).get("reserves");
        @SuppressWarnings("unchecked") List<Map<String, Object>> candidates = (List<Map<String, Object>>) reserves.get(0).get("candidates");
        List<Long> named = candidates.stream().map(c -> (Long) c.get("id")).toList();
        w.chooseReserves(team(w).getId(), named);
        List<Long> kept = w.reservesOf(team(w).getId(), w.upcomingYear(), 1);
        game.carryOn();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
        assertTrue(w.driverMarket().isEmpty() && w.player().get().getReserveTargets().isEmpty());
        List<Long> joined = w.contractsOfTeam(team(w).getId()).stream().filter(c -> c.getType() == ContractType.RESERVE && !c.isTerminated() && c.getStartSeason() == w.currentSeason().get().getYear()).map(SeatContract::getDriverId).filter(d -> !kept.contains(d)).toList();
        assertTrue(named.containsAll(joined));
    }

    @Test void nobodyYouDidNotNameIsAReserve() throws Exception {
        Game game = start(true);
        toMarket(game);
        List<Long> kept = game.requireWorld().reservesOf(team(game.requireWorld()).getId(), game.requireWorld().upcomingYear(), 1);
        while(game.pause() != Game.Pause.IN_SEASON)
            game.carryOn();
        World w = game.requireWorld();
        assertEquals(kept, w.reservesOf(team(w).getId(), w.currentSeason().get().getYear(), 1));
    }

    @Test void offersFollowTheRules() throws Exception {
        Game game = start(true);
        toMarket(game);
        while(new MarketRounds(game.dice()).available(game.requireWorld(), own(game.requireWorld()), -1) < 0 || MarketRounds.freeSeats(game.requireWorld(), team(game.requireWorld()).getId(), -1) != 1){   // one contract ended
            game = start(true);
            toMarket(game);
        }
        World w = game.requireWorld();
        MarketRounds rounds = new MarketRounds(game.dice());
        long t = team(w).getId(), least = w.minimumSalary(t);
        List<Long> free = w.drivers().stream().filter(d -> d.getStatus() != io.rollingstart.DriverStatus.RETIRED && w.raceContractOf(d.getId(), w.upcomingYear(), 1).isEmpty() && rounds.couldSign(w, d.getId(), team(w))).map(d -> d.getId()).toList();
        long first = free.get(0), second = free.get(1), budget = MarketRounds.available(w, own(w), -1);
        assertThrows(IllegalArgumentException.class, () -> rounds.bid(w, first, t, 1, least - 1));
        assertThrows(IllegalArgumentException.class, () -> rounds.bid(w, first, t, 1, budget + 1));
        assertThrows(IllegalArgumentException.class, () -> rounds.bid(w, first, t, 9, least));
        assertThrows(IllegalArgumentException.class, () -> rounds.match(w, first, least));
        rounds.bid(w, first, t, 2, least);
        assertEquals(budget - least, MarketRounds.available(w, own(w), -1));
        assertThrows(IllegalStateException.class, () -> rounds.bid(w, second, t, 1, least));   // the only seat has an offer out
        rounds.bid(w, first, t, 3, least + 1);   // a new offer replaces it
        assertEquals(1, w.driverMarket().get().pending().size());
        rounds.withdraw(w, first);
        rounds.bid(w, second, t, 1, least);
        long elsewhere = w.seatContracts().stream().filter(c -> c.getType() == ContractType.RACE && c.isActiveIn(w.upcomingYear(), 1) && w.series(w.team(c.getTeamId()).getSeriesId()).isTopTier()).findFirst().get().getDriverId();
        assertThrows(RuntimeException.class, () -> rounds.bid(w, elsewhere, t, 1, least));   // under contract, and no step up
    }

    @Test void buyoutsDoubleForNewDeals() throws Exception {
        Game game = start(true);
        game.finishSeason();
        game.finishAdditions();
        World w = game.requireWorld();
        int next = w.upcomingYear();
        boolean fresh = false, old = false;
        for(SeatContract c : w.seatContracts()){
            if(c.getType() != ContractType.RACE || !c.isActiveIn(next, 1))
                continue;
            long left = 0;
            for(int y = next; y <= c.getEndSeason(); y++)
                left += c.salaryFor(y);
            assertEquals(c.getStartSeason() == next ? 2 * left : left, w.buyout(c, -1));
            assertEquals(0, w.buyout(c, w.team(c.getTeamId()).getOrganizationId()));
            fresh |= c.getStartSeason() == next;
            old |= c.getStartSeason() < next;
        }
        assertTrue(fresh && old);
    }

    // Seasons in the lowest series until drivers have left, stayed, and been bought from others
    @Test void driversAreBoughtAndKept() throws Exception {
        boolean left = false, stayed = false, bought = false;
        for(int career = 0; career < 60 && !(left && stayed && bought); career++){
            Game game = start(career % 3 == 2);
            for(int season = 0; season < 8; season++){
                World w = game.requireWorld();
                w.adjustBalance(own(w), Math.max(0, 80_000_000 - w.playerOrganization().get().getBalance()));   // never in trouble
                toMarket(game);
                w.adjustBalance(own(w), Math.max(0, 80_000_000 - w.playerOrganization().get().getBalance()));
                MarketRounds rounds = new MarketRounds(game.dice());
                while(game.pause() == Game.Pause.MARKET){
                    DriverMarket market = w.driverMarket().get();
                    for(DriverMarket.Approach a : market.approaches()){
                        assertTrue(market.round() > 1);
                        if(season % 2 == 0 && MarketRounds.mostToKeep(w, a.bid().driverId()) > w.raceContractOf(a.bid().driverId(), w.upcomingYear(), 1).get().salaryFor(w.upcomingYear()))
                            rounds.match(w, a.bid().driverId(), MarketRounds.mostToKeep(w, a.bid().driverId()));
                    }
                    long money = money(w), mine = w.playerOrganization().get().getBalance();
                    int before = w.getBuyouts().size();
                    for(Team t : w.activeTeamsOf(own(w)))
                        for(SeatContract c : w.seatContracts()){
                            if(c.getType() == ContractType.RACE && c.isActiveIn(w.upcomingYear(), 1) && MarketRounds.freeSeats(w, t.getId(), -1) > 0 && rounds.couldSign(w, c.getDriverId(), t)){
                                long buyout = w.buyout(c, own(w)), ask = FinanceEngine.salaryAsk(w, c.getDriverId(), t.getId());
                                if(buyout + ask <= MarketRounds.available(w, own(w), -1))
                                    rounds.bid(w, c.getDriverId(), t.getId(), 1, ask);
                            }
                        }
                    game.carryOn();
                    assertEquals(money, money(w));   // it only changes hands
                    long net = 0;
                    for(Buyout b : w.getBuyouts().subList(before, w.getBuyouts().size()))
                        net += w.team(b.fromTeamId()).getOrganizationId() == own(w) ? b.amount() : w.team(b.toTeamId()).getOrganizationId() == own(w) ? -b.amount() : 0;
                    assertEquals(mine + net, w.playerOrganization().get().getBalance());
                    if(w.driverMarket().isPresent())
                        for(DriverMarket.Event e : w.driverMarket().get().events()){
                            if(e.kind() == DriverMarket.Kind.LEFT){
                                left = true;
                                assertTrue(w.contractsOfDriver(e.driverId()).stream().anyMatch(c -> c.getEndReason().filter(r -> r == ContractEndReason.PROMOTED).isPresent()));
                                assertEquals(e.otherTeamId(), w.raceContractOf(e.driverId(), w.upcomingYear(), 1).get().getTeamId());
                            }
                            if(e.kind() == DriverMarket.Kind.STAYED){
                                stayed = true;
                                assertEquals(e.amount(), w.raceContractOf(e.driverId(), w.upcomingYear(), 1).get().salaryFor(w.upcomingYear()));
                            }
                            bought |= e.kind() == DriverMarket.Kind.SIGNED && e.amount() > 0;
                        }
                }
                while(game.pause() != Game.Pause.IN_SEASON)
                    game.carryOn();
                World started = game.requireWorld();
                int year = started.currentSeason().get().getYear();
                if(started.getBuyouts().stream().anyMatch(b -> b.season() == year && (started.team(b.fromTeamId()).getOrganizationId() == own(started) || started.team(b.toTeamId()).getOrganizationId() == own(started))))
                    assertTrue(NewsViews.news(started, year).get("items").toString().contains("to buy out"));
                if(season == 4){
                    game.saves().flush();
                    int count = w.getBuyouts().size();
                    game.load("Mine" + games.size());
                    assertEquals(count, game.requireWorld().getBuyouts().size());
                }
            }
        }
        assertTrue(left && stayed && bought, left + " " + stayed + " " + bought);
    }

    @Test void staffCanTakeOverHalfway() throws Exception {
        Game game = start(true);
        toMarket(game);
        game.carryOn();
        game.runArea(StaffArea.MARKET, false);
        assertEquals(Game.Pause.IN_SEASON, game.pause());
        World w = game.requireWorld();
        assertEquals(w.series(team(w).getSeriesId()).seatsPerTeam(), w.raceDriversOf(team(w).getId(), w.currentSeason().get().getYear(), 1).size());
        assertTrue(w.driverMarket().isEmpty());
        game.finishSeason();
        game.finishAdditions();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
    }

    @Test void skippingStopsForYourDrivers() throws Exception {
        for(int i = 0; i < 4; i++){
            Game game = start(false);
            for(int season = 0; season < 5; season++){
                toMarket(game);
                game.skipMarket();
                World w = game.requireWorld();
                Optional<DriverMarket> market = w.driverMarket();
                assertTrue(game.pause() != Game.Pause.MARKET || !market.get().approaches().isEmpty() || !market.get().events().isEmpty() || MarketRounds.fillingSeats(w));
                while(game.pause() != Game.Pause.IN_SEASON)
                    game.carryOn();
            }
        }
    }

    // ---------------------------------------------------------------- 2.1: the player's own last seats, and their offers

    // A market with a seat free at the player's team
    private Game withASeat(boolean top) throws Exception {
        for(int i = 0; i < 30; i++){
            Game game = start(top);
            toMarket(game);
            World w = game.requireWorld();
            if(MarketRounds.freeSeats(w, team(w).getId(), -1) > 0)
                return game;
        }
        throw new AssertionError("No seat came free");
    }
    private static void toTheEnd(Game game) throws Exception {
        for(int round = 0; round < 5; round++)
            game.carryOn();
    }
    private static List<Long> couldSign(Game game, boolean free){
        World w = game.requireWorld();
        MarketRounds rounds = new MarketRounds(game.dice());
        return w.drivers().stream().filter(d -> d.getStatus() != io.rollingstart.DriverStatus.RETIRED && w.raceContractOf(d.getId(), w.upcomingYear(), 1).isEmpty() == free && rounds.couldSign(w, d.getId(), team(w))).map(d -> d.getId()).toList();
    }

    @Test void thePlayerFillsTheirOwnLastSeats() throws Exception {
        for(boolean top : new boolean[]{ true, false }){
            Game game = withASeat(top);
            World w = game.requireWorld();
            long t = team(w).getId(), least = w.minimumSalary(t);
            toTheEnd(game);
            assertTrue(MarketRounds.fillingSeats(w) && !MarketRounds.racesDone(w));
            assertEquals(Game.Pause.MARKET, game.pause());
            for(Team other : w.teams())   // everyone else is done
                if(other.getStatus() == io.rollingstart.TeamStatus.ACTIVE && other.getId() != t)
                    assertEquals(0, w.openRaceSeats(other.getId()));
            assertEquals(true, DecisionViews.market(w, game.dice()).get("filling"));
            assertTrue(couldSign(game, false).isEmpty());
            game.saves().flush();   // it can wait in a save
            game.load("Mine" + games.size());
            World now = game.requireWorld();
            assertTrue(MarketRounds.fillingSeats(now));
            MarketRounds rounds = new MarketRounds(game.dice());
            while(MarketRounds.fillingSeats(now)){
                long driver = couldSign(game, true).get(0);
                assertThrows(IllegalArgumentException.class, () -> rounds.bid(now, driver, t, 2, least - 1));
                rounds.bid(now, driver, t, 2, least);
                SeatContract c = now.raceContractOf(driver, now.upcomingYear(), 1).get();
                assertEquals(t, c.getTeamId());
                assertEquals(2, c.lengthInSeasons());
                assertEquals(PastOffer.Result.SIGNED, now.lastOffer(driver).get().result());
            }
            assertEquals(Game.Pause.RESERVES, game.pause());
            while(game.pause() != Game.Pause.IN_SEASON)
                game.carryOn();
        }
    }

    @Test void seatsLeftToTheStaffAreCheapAndShort() throws Exception {
        for(boolean top : new boolean[]{ true, false }){
            Game game = withASeat(top);
            World w = game.requireWorld();
            long t = team(w).getId();
            toTheEnd(game);
            List<Long> before = w.raceDriversOf(t, w.upcomingYear(), 1);
            game.skipMarket();
            assertTrue(MarketRounds.racesDone(w));
            List<Long> signed = w.raceDriversOf(t, w.upcomingYear(), 1).stream().filter(d -> !before.contains(d)).toList();
            assertFalse(signed.isEmpty());
            for(long d : signed){
                SeatContract c = w.raceContractOf(d, w.upcomingYear(), 1).get();
                long paid = c.salaryFor(w.upcomingYear()) - c.getSubsidy().map(s -> s.amounts().get(0)).orElse(0L);
                assertEquals(w.minimumSalary(t), paid);
                assertEquals(1, c.lengthInSeasons());
                assertEquals(PastOffer.Result.STAFF, w.lastOffer(d).get().result());
            }
            assertEquals(signed.size(), w.driverMarket().get().events().stream().filter(e -> e.kind() == DriverMarket.Kind.STAFF).count());
        }
    }

    @Test void offersAreRememberedWithHowTheyEnded() throws Exception {
        Game game = withASeat(true);
        World w = game.requireWorld();
        MarketRounds rounds = new MarketRounds(game.dice());
        long t = team(w).getId(), least = w.minimumSalary(t), driver = couldSign(game, true).get(0);
        rounds.bid(w, driver, t, 1, least);
        rounds.bid(w, driver, t, 2, least + 5);   // before the round is played: only the new one counts
        assertEquals(1, w.getPastOffers().size());
        assertEquals(PastOffer.Result.OUT, w.lastOffer(driver).get().result());
        rounds.withdraw(w, driver);
        PastOffer last = w.lastOffer(driver).get();
        assertEquals(PastOffer.Result.WITHDRAWN, last.result());
        assertEquals(least + 5, last.salary());
        Object shown = ((List<?>) DecisionViews.market(w, game.dice()).get("candidates")).stream().filter(c -> ((Map<?, ?>) c).get("last") != null).findFirst().map(c -> ((Map<?, ?>) c).get("last")).orElse(null);
        if(shown != null)   // among the best listed
            assertEquals(Map.of("teamId", t, "salary", least + 5, "seasons", 2), shown);
        rounds.bid(w, driver, t, 3, least);
        toTheEnd(game);
        last = w.lastOffer(driver).get();
        assertTrue(last.result() == PastOffer.Result.SIGNED || last.result() == PastOffer.Result.OUTBID, last.toString());
        assertEquals(last.result() == PastOffer.Result.OUTBID, last.otherTeamId() != null);
        assertEquals(last.result() == PastOffer.Result.SIGNED, w.raceContractOf(driver, w.upcomingYear(), 1).filter(c -> c.getTeamId() == t).isPresent());
        List<PastOffer> kept = List.copyOf(w.getPastOffers());
        game.saves().flush();
        game.load("Mine" + games.size());
        assertEquals(kept, game.requireWorld().getPastOffers());
        assertEquals(kept.size(), DecisionViews.pastOffers(game.requireWorld()).size());
    }

    // Random offers for ten seasons: every seat stays filled and every page builds
    @Test void anythingGoes() throws Exception {
        for(int seed = 0; seed < 4; seed++){
            Game game = start(seed % 2 == 0);
            for(StaffArea a : StaffArea.values())
                game.requireWorld().runArea(a, true);
            Random random = new Random(seed);
            int signed = 0;
            for(int season = 0; season < 10; season++){
                World w = game.requireWorld();
                game.finishSeason();
                w.adjustBalance(own(w), Math.max(0, 5_000_000 * random.nextInt(6) - w.playerOrganization().get().getBalance()));
                game.finishAdditions();
                while(game.pause() != Game.Pause.IN_SEASON){
                    if(game.pause() == Game.Pause.MARKET){
                        MarketRounds rounds = new MarketRounds(game.dice());
                        Map<String, Object> view = DecisionViews.market(w, game.dice());
                        for(Object o : (List<?>) view.get("candidates")){
                            Map<?, ?> row = (Map<?, ?>) o, option = (Map<?, ?>) ((List<?>) row.get("options")).get(0);
                            long t = (Long) option.get("teamId"), least = (Long) option.get("least"), most = (Long) option.get("most");
                            if(random.nextInt(4) != 0 || MarketRounds.freeSeats(w, t, (Long) row.get("id")) < 1)
                                continue;
                            long can = MarketRounds.available(w, own(w), (Long) row.get("id")) - (Long) row.get("buyout");
                            if(can >= least)
                                rounds.bid(w, (Long) row.get("id"), t, 1 + random.nextInt(4), Math.min(Math.min(most, can), Math.max(least, (Long) option.get("ask"))));
                        }
                        if(random.nextInt(4) == 0 && !MarketRounds.racesDone(w))
                            w.driverMarket().get().leading().stream().filter(b -> w.team(b.teamId()).getOrganizationId() == own(w)).findFirst().ifPresent(b -> rounds.withdraw(w, b.driverId()));
                        DecisionViews.market(w, game.dice());
                    }
                    game.carryOn();
                    if(w.driverMarket().isPresent())
                        signed += w.driverMarket().get().events().stream().filter(e -> e.kind() == DriverMarket.Kind.SIGNED).count();
                }
                assertTrue(w.getPastOffers().stream().noneMatch(o -> o.result() == PastOffer.Result.OUT));
                int year = w.currentSeason().get().getYear();
                for(Team t : w.teams())
                    if(t.getStatus() == io.rollingstart.TeamStatus.ACTIVE)
                        assertEquals(w.series(t.getSeriesId()).seatsPerTeam(), w.raceDriversOf(t.getId(), year, 1).size());
            }
            assertTrue(signed > 0, "signed " + signed);
            assertFalse(NewsViews.years(game.requireWorld()).isEmpty());
        }
    }
}
