package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.AbsenceReason;
import io.rollingstart.ContractEndReason;
import io.rollingstart.ContractType;
import io.rollingstart.Driver;
import io.rollingstart.Gender;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.OfferRefusal;
import io.rollingstart.SeatContract;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.StartingMoney;
import io.rollingstart.Team;
import io.rollingstart.World;
import io.rollingstart.engine.EngineerEngine;
import io.rollingstart.engine.MidSeasonMarket;
import io.rollingstart.engine.OfferEngine;
import io.rollingstart.engine.PlayerEngine;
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

// 2.0, Organization mode: the decisions an owner can take from their staff
public class StaffDecisionsTest {
    @TempDir Path dir;
    private final List<Game> games = new ArrayList<>();

    // A Quick Start with Vale Motorsport in its top series, everything run by the player
    private Game top() throws Exception {
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        game.organizationMode("Mine" + games.size(), null, new Game.NewOwner("Robin Vale", 40, Nationality.GBR, Gender.FEMALE, ManagementStyle.NEUTRAL, StartingMoney.WEALTHY));
        World w = game.requireWorld();
        game.found(w.allSeries().stream().min(Comparator.comparingInt(Series::getTier)).get().getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        w.adjustBalance(own(w), 50_000_000);
        for(StaffArea a : StaffArea.values())
            w.runArea(a, a != StaffArea.MARKET);   // see MarketRoundsTest
        return game;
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
    private static void rounds(Game game, int count) throws Exception {
        for(int i = 0; i < count; i++)
            game.runRound();
    }
    // From wherever the offseason waits to the new season, deciding nothing
    private static void toSeason(Game game) throws Exception {
        for(int i = 0; i < 10 && game.pause() != Game.Pause.IN_SEASON; i++)
            switch(game.pause()){
                case ADDITIONS -> game.finishAdditions();
                case RE_SIGNING, ACADEMY, ENGINEERS, SPENDING -> game.carryOn();
                default -> throw new IllegalStateException("" + game.pause());
            }
        assertEquals(Game.Pause.IN_SEASON, game.pause());
    }
    private static long first(World w){
        return w.raceDriversOf(team(w).getId(), w.currentSeason().get().getYear(), 1).get(0);
    }

    @Test void theOffseasonWaitsOnlyForWhatYouRun() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        game.finishSeason();
        assertEquals(Game.Pause.ADDITIONS, game.pause());
        game.finishAdditions();
        assertEquals(Game.Pause.RE_SIGNING, game.pause());
        game.saves().flush();
        game.load("Mine1");
        assertEquals(Game.Pause.RE_SIGNING, game.pause());   // a save resumes where it waited
        game.carryOn();
        assertEquals(Game.Pause.ACADEMY, game.pause());
        game.carryOn();
        assertEquals(Game.Pause.ENGINEERS, game.pause());
        game.carryOn();
        assertEquals(Game.Pause.SPENDING, game.pause());   // what to spend, then what it did
        game.carryOn();
        assertEquals(Game.Pause.SPENDING, game.pause());
        assertTrue(game.requireWorld().development().isDone());
        game.carryOn();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
        assertThrows(IllegalStateException.class, game::carryOn);
        w = game.requireWorld();
        assertEquals(w.series(team(w).getSeriesId()).getCarsPerTeam(), w.engineers().of(team(w).getId(), w.currentSeason().get().getYear()).size());   // staff fill what you leave
        for(StaffArea a : StaffArea.values())
            w.runArea(a, false);
        game.finishSeason();
        game.finishAdditions();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
    }

    @Test void nobodyIsReSignedBehindYourBack() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        game.finishSeason();
        int now = w.currentSeason().get().getYear();
        List<Long> leaving = w.contractsOfTeam(team(w).getId()).stream().filter(c -> c.getEndSeason() == now && !c.isTerminated()).map(SeatContract::getDriverId).toList();
        game.finishAdditions();
        game.carryOn();
        assertEquals(Game.Pause.ACADEMY, game.pause());
        for(long d : leaving)
            assertTrue(w.contractsOfDriver(d).stream().noneMatch(c -> c.getTeamId() == team(w).getId() && c.getStartSeason() == now + 1));
    }

    @Test void offersOpenAfterAQuarterAndOnlyOnce() throws Exception {
        Game found = top();
        while(found.requireWorld().contractsOfTeam(team(found.requireWorld()).getId()).stream().noneMatch(c -> c.getEndSeason() == c.getStartSeason()))
            found = top();   // somebody's contract has to be ending
        Game game = found;
        World w = game.requireWorld();
        int now = w.currentSeason().get().getYear(), races = w.currentSeason().get().raceCount(team(w).getSeriesId());
        long reserveOrRacer = w.contractsOfTeam(team(w).getId()).stream().filter(c -> c.getEndSeason() == now).map(SeatContract::getDriverId).findFirst().get();
        assertTrue(OfferEngine.whyNot(w, reserveOrRacer, own(w)).get().startsWith("Too early"));
        rounds(game, (int) Math.ceil(races * 0.25));
        assertEquals(Optional.empty(), OfferEngine.whyNot(w, reserveOrRacer, own(w)));
        ContractType type = OfferEngine.seats(w, reserveOrRacer, own(w)).isEmpty() ? ContractType.RESERVE : ContractType.RACE;
        long ask = OfferEngine.ask(w, reserveOrRacer, team(w), type);
        SeatContract next = null;
        for(int seed = 0; next == null && seed < 200; seed++){
            OfferEngine engine = new OfferEngine(new io.rollingstart.RandomDiceRoller(new Random(seed)));
            if(OfferEngine.whyNot(w, reserveOrRacer, own(w)).isPresent())
                break;
            next = engine.offer(w, own(w), reserveOrRacer, team(w).getId(), type, 1, ask).orElse(null);
        }
        if(next == null){   // turned down: not again until three more races
            assertTrue(w.offerRefusal(reserveOrRacer).isPresent());
            assertThrows(IllegalStateException.class, () -> new OfferEngine(game.dice()).offer(w, own(w), reserveOrRacer, team(w).getId(), type, 1, ask));
            return;
        }
        assertEquals(now + 1, next.getStartSeason());
        assertEquals(1, next.getStartRound());
        assertTrue(OfferEngine.whyNot(w, reserveOrRacer, own(w)).isPresent() || type == ContractType.RESERVE);
        game.autosave();
        game.saves().flush();
        game.load("Mine" + games.size());   // signed a season ahead, and still there after a save
        assertTrue(game.requireWorld().contractsOfDriver(reserveOrRacer).stream().anyMatch(c -> c.getStartSeason() == now + 1));
        game.finishSeason();
        toSeason(game);
    }

    @Test void refusalsAreLimited() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        rounds(game, 4);
        long d = first(w);
        int now = w.currentSeason().get().getYear(), run = w.resultsFor(now, team(w).getSeriesId()).size();
        if(w.raceContractOf(d, now, 1).get().getEndSeason() != now)
            return;   // in the first year of a longer deal
        w.recordRefusal(new OfferRefusal(d, now, false, 1, run));
        assertTrue(OfferEngine.whyNot(w, d, own(w)).get().contains("3 races"));
        rounds(game, 3);
        assertEquals(Optional.empty(), OfferEngine.whyNot(w, d, own(w)));
        w.recordRefusal(new OfferRefusal(d, now, false, 2, run + 3));
        rounds(game, 3);
        assertTrue(OfferEngine.whyNot(w, d, own(w)).get().contains("offseason"));
    }

    @Test void extendingReplacesTheYearsLeft() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        for(int season = 0; season < 30; season++){
            rounds(game, 5);
            int now = w.currentSeason().get().getYear();
            for(Team t : w.activeTeamsOf(own(w)))
                for(long d : w.raceDriversOf(t.getId(), now, 6)){
                    SeatContract old = w.raceContractOf(d, now, 6).get();
                    if(old.getStartSeason() == now && old.getEndSeason() > now){
                        assertEquals("In the first year of their contract", OfferEngine.whyNot(w, d, own(w)).get());
                        continue;
                    }
                    if(old.getEndSeason() <= now || OfferEngine.whyNot(w, d, own(w)).isPresent())
                        continue;
                    SeatContract fresh = w.signOwnDriver(d, t.getId(), ContractType.RACE, 4, w.minimumSalary(t.getId()));
                    assertEquals(now + 4, fresh.getEndSeason());
                    assertEquals(ContractEndReason.EXTENDED, old.getEndReason().get());
                    assertTrue(old.isActiveIn(now, 14) && !old.isActiveIn(now + 1, 1));
                    assertFalse(w.atRiskOfDrop(old.getId()));
                    game.finishSeason();
                    return;
                }
            game.finishSeason();
            toSeason(game);
        }
        throw new AssertionError("Nobody had a longer contract in thirty seasons");
    }

    @Test void payAndStepsChangeTheAnswer() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        rounds(game, 5);
        long d = first(w);
        long ask = OfferEngine.ask(w, d, team(w), ContractType.RACE);
        double fair = OfferEngine.refusal(w, d, team(w), ContractType.RACE, ask);
        assertTrue(OfferEngine.refusal(w, d, team(w), ContractType.RACE, ask / 2) > fair);
        assertTrue(OfferEngine.refusal(w, d, team(w), ContractType.RACE, ask * 2) <= fair);
    }

    // A reserve who races for somebody else can stay in reserve, and one kept on can still be promoted
    @Test void reservesCanStayOrMoveUp() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        boolean stayed = false, promoted = false;
        for(int season = 0; season < 40 && !(stayed && promoted); season++){
            w.adjustBalance(own(w), Math.max(0, 50_000_000 - w.playerOrganization().get().getBalance()));
            game.finishSeason();
            game.finishAdditions();
            int next = w.upcomingYear(), last = w.currentSeason().get().roundCount();
            for(long d : w.reservesOf(team(w).getId(), next - 1, last)){
                if(w.driver(d).getStatus() == io.rollingstart.DriverStatus.RETIRED || OfferEngine.reservePlace(w, d, own(w)).isEmpty())
                    continue;
                assertEquals(Optional.empty(), OfferEngine.whyNot(w, d, own(w)));
                boolean elsewhere = w.raceContractOf(d, next, 1).isPresent();
                assertTrue(!elsewhere || OfferEngine.seats(w, d, own(w)).isEmpty());
                w.signOwnDriver(d, team(w).getId(), ContractType.RESERVE, 1, OfferEngine.ask(w, d, team(w), ContractType.RESERVE));
                stayed |= elsewhere;
                if(!elsewhere && OfferEngine.seats(w, d, own(w)).contains(team(w))){
                    w.signOwnDriver(d, team(w).getId(), ContractType.RACE, 1, w.minimumSalary(team(w).getId()));
                    assertTrue(w.reserveContractOf(d, next, 1).isEmpty());
                    promoted = true;
                }
            }
            toSeason(game);
        }
        assertTrue(stayed && promoted, stayed + " " + promoted);
    }

    @Test void restedDriversSitOutOnce() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        for(int season = 0; season < 10; season++){
            game.finishSeason();   // a new team starts without reserves
            toSeason(game);
            int year = w.currentSeason().get().getYear(), races = w.currentSeason().get().roundCount();
            long id = team(w).getId();
            w.adjustBalance(own(w), 20_000_000);
            for(int round = 1; round < races; round++){
                long d = w.raceDriversOf(id, year, round).get(0);
                DecisionViews.lineups(w);
                w.restDriver(d, true);
                game.runRound();
                if(w.currentSeason().get().trackFor(team(w).getSeriesId(), round).isEmpty())
                    continue;   // a week off since a race was voted out
                assertTrue(w.requirePlayer().getResting().isEmpty());
                boolean rested = w.absenceCovering(d, year, round).filter(a -> a.getReason() == AbsenceReason.RESTED).isPresent();
                if(rested){
                    assertFalse(w.lineupOf(id, year, round).get().contains(d));
                    if(game.pause() != Game.Pause.IN_SEASON)
                        break;   // that was the last race, since a later one was voted out
                    game.runRound();
                    assertTrue(w.absenceCovering(d, year, round + 1).filter(a -> a.getReason() == AbsenceReason.RESTED).isEmpty());
                    return;
                }
            }
        }
        throw new AssertionError("Nobody was ever rested");
    }

    @Test void onlyYourOwnLineups() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        Team other = w.teams().stream().filter(t -> t.getOrganizationId() != own(w)).findFirst().get();
        assertThrows(IllegalArgumentException.class, () -> w.chooseStandIns(other.getId(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> w.restDriver(w.raceDriversOf(other.getId(), w.currentSeason().get().getYear(), 1).get(0), true));
        w.runArea(StaffArea.LINEUPS, false);
        assertThrows(IllegalStateException.class, () -> w.restDriver(first(w), true));
    }

    @SuppressWarnings("unchecked")
    @Test void youPickYourAcademy() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        game.finishSeason();
        game.finishAdditions();
        game.carryOn();
        assertEquals(Game.Pause.ACADEMY, game.pause());
        int before = w.academyMembers(own(w), w.upcomingYear()).size();
        List<Map<String, Object>> eligible = (List<Map<String, Object>>) DecisionViews.academy(w).get("eligible");
        List<Long> targets = eligible.stream().limit(10).map(r -> (Long) r.get("id")).toList();
        w.chooseAcademyTargets(targets);
        assertTrue(eligible.stream().allMatch(r -> List.of("Likely to join", "Unsure", "Unlikely to join").contains(r.get("chance"))));
        assertEquals(DecisionViews.academy(w).get("eligible"), DecisionViews.academy(w).get("eligible"));   // looking changes nothing
        game.carryOn();
        assertEquals(Game.Pause.ACADEMY, game.pause());   // their answers, and a second look
        game.saves().flush();
        Map<?, ?> answers = DecisionViews.academy(new SaveManager(dir).load("Mine1"));
        assertEquals(targets, ((List<?>) answers.get("answers")).stream().map(r -> ((Map<?, ?>) r).get("id")).toList());
        for(Map<?, ?> r : ((List<Map<?, ?>>) (List<?>) DecisionViews.academy(w).get("answers")))
            assertEquals(r.get("yours"), w.academyOf((Long) r.get("id"), w.upcomingYear()).filter(x -> x.getOrganizationId() == own(w)).isPresent());
        List<Long> joined = w.academyContracts().stream().filter(a -> a.getOrganizationId() == own(w) && a.getJoinedSeason() == w.upcomingYear()).map(a -> a.getDriverId()).toList();
        assertTrue(targets.containsAll(joined) && joined.size() <= 4);
        if(joined.isEmpty())
            return;   // they all preferred another academy
        assertEquals(before + joined.size(), w.academyMembers(own(w), w.upcomingYear()).size());
        // Next year one is let go
        toSeason(game);
        game.finishSeason();
        game.finishAdditions();
        game.carryOn();
        long gone = w.academyMembers(own(w), w.upcomingYear()).get(0);
        w.exitAcademy(w.academyOf(gone, w.upcomingYear()).get().getId(), io.rollingstart.AcademyExitReason.DROPPED);
        assertFalse(w.academyMembers(own(w), w.upcomingYear()).contains(gone));
    }

    // 2.1: if what a step waited for goes away (the last academy member let go, with no top-tier
    // team), Continue carries on instead of leaving the offseason stuck part-way through it
    @Test void anOffseasonThatNoLongerWaitsCarriesOn() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        game.finishSeason();
        game.finishAdditions();
        game.carryOn();
        assertEquals(Game.Pause.ACADEMY, game.pause());
        w.runArea(StaffArea.ACADEMY, false);   // behind the game's back, as letting the last member go was
        assertEquals(Game.Pause.NONE, game.pause());
        assertEquals(9, w.offseasonStep());
        game.carryOn();
        assertEquals(Game.Pause.ENGINEERS, game.pause());
        toSeason(game);
        assertThrows(IllegalStateException.class, game::carryOn);   // nothing to carry on in a season
    }

    @Test void youHireEngineers() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        game.finishSeason();
        game.finishAdditions();
        game.carryOn();
        game.carryOn();
        assertEquals(Game.Pause.ENGINEERS, game.pause());
        EngineerEngine engine = new EngineerEngine(game.dice(), game.names());
        for(var e : w.engineers().of(team(w).getId(), w.upcomingYear()))
            if(w.engineers().contractOf(e.getId(), w.upcomingYear()).get().startSeason() < w.upcomingYear())   // not one who has just followed a driver here
                engine.letGo(w, e.getId());
        if(w.engineers().of(team(w).getId(), w.upcomingYear()).size() == w.series(team(w).getSeriesId()).getCarsPerTeam())
            return;
        var candidates = EngineerEngine.candidates(w, team(w).getId());
        assertThrows(IllegalArgumentException.class, () -> engine.hireFor(w, candidates.get(0).engineer().getId(), team(w).getId(), 9, 1));
        w.adjustBalance(own(w), 50_000_000);
        Long hired = null;
        for(var c : candidates.stream().filter(c -> c.interested()).toList()){   // now and then one refuses
            long id = c.engineer().getId(), pay = w.engineers().ask(id, team(w).getId()) * 3 / 2;
            if(engine.hireFor(w, id, team(w).getId(), 2, pay).isPresent()){
                assertEquals(pay, w.engineers().contractOf(id, w.upcomingYear()).get().salary());
                hired = id;
                break;
            }
            assertThrows(IllegalStateException.class, () -> engine.hireFor(w, id, team(w).getId(), 2, pay));   // not twice an offseason
        }
        long pick = hired;
        DecisionViews.engineers(w);
        toSeason(game);
        assertTrue(w.engineers().of(team(w).getId(), w.currentSeason().get().getYear()).stream().anyMatch(e -> e.getId() == pick));
        assertTrue(w.engineers().seatOf(pick, w.currentSeason().get().getYear()).isPresent());
    }

    @Test void anotherTeamEachOffseason() throws Exception {
        Game game = top();
        World w = game.requireWorld();
        Series lowest = w.allSeries().stream().max(Comparator.comparingInt(Series::getTier)).get();
        PlayerEngine engine = new PlayerEngine(game.dice());
        assertThrows(IllegalStateException.class, () -> engine.foundAnother(w, lowest.getId(), "Vale Juniors", Nationality.GBR, game.names()));
        game.finishSeason();
        w.changeTeamLimits(lowest.getId(), w.activeTeamsIn(lowest.getId()).size() + 1, lowest.getMaxTeams() + 2);   // short of teams, so no vote (VoteTest has those)
        long balance = w.playerOrganization().get().getBalance();
        assertTrue(engine.foundAnother(w, lowest.getId(), "Vale Juniors", Nationality.GBR, game.names()).isEmpty());
        Team second = w.activeTeamsOf(own(w)).get(1);
        assertEquals(balance - w.votes().fees().get(w.votes().fees().size() - 1).total(), w.playerOrganization().get().getBalance());
        assertEquals(2, w.activeTeamsOf(own(w)).size());
        assertThrows(IllegalStateException.class, () -> engine.foundAnother(w, lowest.getId(), "Third", Nationality.GBR, game.names()));
        toSeason(game);
        assertFalse(w.raceDriversOf(second.getId(), w.currentSeason().get().getYear(), 1).isEmpty());
    }

    // Ten seasons deciding at random: whatever a player does, the world stays sound and every page builds
    @Test void anythingGoes() throws Exception {
        int movedAtAll = 0;   // a career may never be voted a second team
        for(int seed = 0; seed < 3; seed++){
            Game game = top();
            World w = game.requireWorld();
            Random random = new Random(seed);
            int signed = 0, moved = 0, dropped = 0;
            OfferEngine offers = new OfferEngine(game.dice());
            for(int season = 0; season < 10; season++){
                w.adjustBalance(own(w), Math.max(0, 40_000_000 - w.playerOrganization().get().getBalance()));
                while(game.pause() == Game.Pause.IN_SEASON){
                    DecisionViews.contracts(w);
                    DecisionViews.lineups(w);
                    for(var row : DecisionViews.drops(w)){
                        List<?> candidates = (List<?>) row.get("candidates");
                        Long pick = candidates.isEmpty() ? null : (Long) ((Map<?, ?>) candidates.get(random.nextInt(candidates.size()))).get("id");
                        new MidSeasonMarket(game.dice()).drop(w, (Long) row.get("contractId"), pick);
                        dropped++;
                        break;
                    }
                    for(Team t : w.activeTeamsOf(own(w)))
                        for(long d : w.raceDriversOf(t.getId(), w.signingYear(), w.signingRound()))
                            if(random.nextInt(8) == 0)
                                w.restDriver(d, true);
                    int[] n = offerAround(w, offers, random);
                    signed += n[0];
                    moved += n[1];
                    game.runRound();
                }
                game.finishSeason();
                try { new PlayerEngine(game.dice()).foundAnother(w, random.nextInt(3), "Vale " + season, Nationality.GBR, game.names()); } catch(IllegalStateException full) { /* no room or not now */ }
                while(game.pause() != Game.Pause.IN_SEASON){
                    if(game.pause() == Game.Pause.RE_SIGNING){
                        int[] n = offerAround(w, offers, random);
                        signed += n[0];
                        moved += n[1];
                    }
                    if(game.pause() == Game.Pause.ADDITIONS)
                        game.finishAdditions();
                    else
                        game.carryOn();
                }
                if(season % 3 == 0){
                    game.saves().flush();
                    game.load("Mine" + games.size());
                    w = game.requireWorld();
                }
            }
            assertTrue(signed > 5, "signed " + signed + " moved " + moved + " dropped " + dropped);
            movedAtAll += moved;
        }
        assertNotEquals(0, movedAtAll);
    }
    private static int[] offerAround(World w, OfferEngine offers, Random random){
        int signed = 0, moved = 0;
        List<Long> own = new ArrayList<>();
        for(Driver d : w.drivers())
            if(d.getStatus() != io.rollingstart.DriverStatus.RETIRED && (w.currentDeal(d.getId(), own(w)).isPresent() || w.academyOf(d.getId(), w.currentSeason().get().getYear()).filter(a -> a.getOrganizationId() == own(w)).isPresent()))
                own.add(d.getId());
        for(long d : own){
            if(random.nextInt(3) != 0 || OfferEngine.whyNot(w, d, own(w)).isPresent())
                continue;
            List<Team> seats = OfferEngine.seats(w, d, own(w));
            if(seats.isEmpty())
                continue;
            Team t = seats.get(random.nextInt(seats.size()));
            long salary = Math.min(OfferEngine.ask(w, d, t, ContractType.RACE), OfferEngine.most(w, d, t, ContractType.RACE));
            boolean elsewhere = w.currentDeal(d, own(w)).filter(c -> c.getTeamId() == t.getId()).isEmpty();
            if(offers.offer(w, own(w), d, t.getId(), ContractType.RACE, 1 + random.nextInt(4), salary).isPresent()){
                signed++;
                if(elsewhere)
                    moved++;
            }
        }
        return new int[]{signed, moved};
    }
}
