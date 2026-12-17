package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.Gender;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.Proposal;
import io.rollingstart.Proposal.Idea;
import io.rollingstart.Proposal.Kind;
import io.rollingstart.Proposal.Status;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.StartingMoney;
import io.rollingstart.Team;
import io.rollingstart.World;
import io.rollingstart.engine.PlayerEngine;
import io.rollingstart.engine.SeasonCalendars;
import io.rollingstart.engine.VoteEngine;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0, Organization mode: votes on new teams, calendars and rules
public class VoteTest {
    @TempDir Path dir;
    private final List<Game> games = new ArrayList<>();

    private Game start() throws Exception {
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        game.organizationMode("Mine" + games.size(), null, new Game.NewOwner("Robin Vale", 40, Nationality.GBR, Gender.FEMALE, ManagementStyle.NEUTRAL, StartingMoney.WEALTHY));
        World w = game.requireWorld();
        game.found(top(w).getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        w.adjustBalance(own(w), 100_000_000);
        return game;
    }
    private static World toVotes(Game game) throws Exception {
        game.finishSeason();
        assertEquals(Game.Pause.ADDITIONS, game.pause());
        assertTrue(game.requireWorld().votes().isOpened());
        return game.requireWorld();
    }
    @AfterEach void finishSaves() throws Exception {
        for(Game game : games)
            game.saves().flush();
    }
    private static Series top(World w){
        return w.allSeries().stream().min(Comparator.comparingInt(Series::getTier)).get();
    }
    private static Series lowest(World w){
        return w.allSeries().stream().max(Comparator.comparingInt(Series::getTier)).get();
    }
    private static long own(World w){
        return w.playerOrganization().get().getId();
    }
    private static VoteEngine votes(Game game){
        return new VoteEngine(game.dice(), game.names());
    }

    @Test void votesAddUpAndPassByTheRules() throws Exception {
        int decided = 0;
        for(int i = 0; i < 4; i++){
            Game game = start();
            World w = game.requireWorld();
            for(int season = 0; season < 4; season++){
                toVotes(game);
                int year = w.upcomingYear();
                for(Proposal p : List.copyOf(VoteEngine.openVotes(w))){
                    assertEquals(top(w).getId(), p.seriesId());   // everything else was settled at once
                    votes(game).cast(w, p.id(), season % 2 == 0);
                }
                game.finishAdditions();
                for(Proposal p : w.votes().of(year)){
                    assertFalse(p.isOpen());
                    if(p.status() == Status.DROPPED)
                        continue;
                    decided++;
                    assertEquals(p.votes(), p.ballots().stream().mapToInt(Proposal.Ballot::votes).sum());
                    assertEquals(p.votesFor(), p.ballots().stream().filter(Proposal.Ballot::yes).mapToInt(Proposal.Ballot::votes).sum());
                    assertEquals(p.idea().kind().isRegulation() ? p.votesFor() * 3 >= p.votes() * 2 : p.votesFor() * 2 > p.votes(), p.passed());
                    assertTrue(p.ballots().stream().allMatch(b -> b.ownerId() != null));
                    if(p.idea().kind() == Kind.NEW_TEAM)
                        assertEquals(p.passed(), p.teamId() != null);
                }
                NewsViews.news(w, year);
            }
        }
        assertTrue(decided > 10);
    }

    @Test void calendarChangesAreRacedNextSeason() throws Exception {
        Game game = start();
        World w = toVotes(game);
        long series = top(w).getId();
        for(Proposal p : List.copyOf(VoteEngine.openVotes(w)))
            votes(game).cast(w, p.id(), false);
        List<SeasonCalendars.Race> before = SeasonCalendars.of(w).races(series);   // with what the others voted for
        long gone = before.get(2).trackId();
        w.votes().propose(series, new Idea(Kind.DROP_RACE, gone, null, null), null, "test", null);
        Proposal open = w.votes().of(w.upcomingYear()).get(w.votes().of(w.upcomingYear()).size() - 1);
        w.votes().decide(open.id(), Status.PASSED, 6, 10, 6, List.of(), null);
        List<SeasonCalendars.Race> after = SeasonCalendars.of(w).races(series);
        assertEquals(before.size() - 1, after.size());
        assertTrue(after.stream().noneMatch(r -> r.trackId() == gone));
        assertTrue(before.containsAll(after));   // everything else keeps its week
        game.finishAdditions();
        while(game.pause() != Game.Pause.IN_SEASON)
            game.carryOn();
        assertEquals(after.stream().map(SeasonCalendars.Race::trackId).toList(), w.currentSeason().get().getCalendars().get(series));
        assertEquals(after.stream().map(SeasonCalendars.Race::week).toList(), w.currentSeason().get().getWeeks().get(series));
    }

    @Test void oneProposalAYearInASeriesYouRaceIn() throws Exception {
        Game game = start();
        World w = game.requireWorld();
        assertTrue(VoteEngine.whyNotPropose(w, top(w).getId()).isPresent());
        toVotes(game);
        assertTrue(VoteEngine.whyNotPropose(w, lowest(w).getId()).isPresent());
        assertTrue(VoteEngine.whyNotPropose(w, top(w).getId()).isEmpty());
        Map<String, Object> ideas = VoteViews.ideas(w, top(w).getId());
        assertFalse(((List<?>) ideas.get("rules")).isEmpty());
        Idea idea = VoteEngine.regulations(w, top(w).getId()).get(0);
        assertThrows(IllegalStateException.class, () -> votes(game).propose(w, lowest(w).getId(), idea));
        Proposal made = votes(game).propose(w, top(w).getId(), idea);
        assertFalse(made.isOpen());
        assertTrue(made.ballots().stream().filter(b -> b.organizationId() == own(w)).allMatch(Proposal.Ballot::yes));
        assertThrows(IllegalStateException.class, () -> votes(game).propose(w, top(w).getId(), idea));
        assertFalse(((List<?>) VoteViews.votes(w).get("mine")).isEmpty());
    }

    // 2.1: a locked spec series can't be voted out of it; an unlocked one can
    @Test void lockedSpecSeriesStaySpec() throws Exception {
        Game game = start();
        World w = game.requireWorld();
        game.finishSeason();
        Series series = top(w);
        Idea own = Idea.of(Kind.OWN_CARS);
        w.changeSpec(series.getId(), 0.3);
        assertTrue(VoteEngine.regulations(w, series.getId()).contains(own));
        w.changeSpecLock(series.getId(), true);
        assertFalse(VoteEngine.regulations(w, series.getId()).contains(own));
        assertThrows(RuntimeException.class, () -> votes(game).propose(w, series.getId(), own));
        for(Series s : w.allSeries())
            if(s.isSpec())
                w.changeSpecLock(s.getId(), true);
        List<Long> locked = w.allSeries().stream().filter(Series::isSpecLocked).map(Series::getId).toList();
        for(int season = 0; season < 6; season++){
            game.finishAdditions();
            while(game.pause() != Game.Pause.IN_SEASON)
                game.carryOn();
            game.finishSeason();
            World now = game.requireWorld();
            locked.forEach(id -> assertTrue(now.series(id).isSpec()));
            assertTrue(now.votes().proposals().stream().noneMatch(p -> p.idea().kind() == Kind.OWN_CARS && locked.contains(p.seriesId())));
        }
    }

    // Every rule there is, voted in one way or another, then raced
    @Test void everyRuleCanChangeAndTheNextSeasonRuns() throws Exception {
        for(Kind kind : Kind.values()){
            if(!kind.isRegulation())
                continue;
            Game game = start();
            World w = toVotes(game);
            Series series = top(w);
            if(kind == Kind.NO_STAGES)
                w.changeStages(series.getId(), 3);
            if(kind == Kind.NO_PLAYOFFS)
                w.changePlayoffs(series.getId(), new io.rollingstart.PlayoffFormat(8, List.of(new io.rollingstart.PlayoffFormat.Round(2, 4)), 1, io.rollingstart.PlayoffFormat.FinalRule.BEST_FINISHER, 5, 1, List.of(3, 2, 1)));
            if(kind == Kind.OWN_CARS)
                w.changeSpec(series.getId(), 0.0);
            if(kind == Kind.COMBUSTION)
                w.changeElectric(series.getId(), true);
            if(kind == Kind.OTHER_POINTS)
                w.changeScoringSystem(lowest(w).getId(), w.addScoringSystem("Simple", List.of(5, 3, 1), 0, 0, 0).getId());
            if(kind == Kind.TYRES)
                new io.rollingstart.engine.TyreEngine(game.dice(), game.names()).supplyNew(w, series.getId(), 3);
            int cars = series.getCarsPerTeam();
            Idea idea = VoteEngine.regulations(w, series.getId()).stream().filter(i -> i.kind() == kind).findFirst().orElse(null);
            if(idea == null){   // a computer owner has already proposed one
                assertTrue(w.votes().of(w.upcomingYear()).stream().anyMatch(p -> p.idea().kind().group() == kind.group()), kind.name());
                continue;
            }
            double before = spread(w, series);
            passAnyway(game, w, series, idea);
            switch(kind){
                case MORE_CARS -> assertEquals(cars + 1, series.getCarsPerTeam());
                case FEWER_CARS -> assertEquals(cars - 1, series.getCarsPerTeam());
                case STAGES -> assertFalse(w.scoringSystem(series.getScoringSystemId()).getStagePoints().isEmpty());
                case PLAYOFFS -> assertTrue(series.getPlayoffs().isPresent());
                case NO_PLAYOFFS -> assertTrue(series.getPlayoffs().isEmpty());
                case SAME_CARS -> assertTrue(series.isSpec());
                case OWN_CARS -> assertFalse(series.isSpec());
                case ELECTRIC -> assertTrue(series.isElectric());
                case COMBUSTION -> assertFalse(series.isElectric());
                case SHAKE_UP -> {
                    assertTrue(spread(w, series) < before);
                    assertTrue(VoteEngine.regulations(w, series.getId()).stream().noneMatch(i -> i.kind() == Kind.SHAKE_UP));
                }
                default -> { }
            }
            game.finishAdditions();
            while(game.pause() != Game.Pause.IN_SEASON)
                game.carryOn();
            game.finishSeason();
        }
    }
    private static double spread(World w, Series s){
        double mean = w.activeTeamsIn(s.getId()).stream().mapToDouble(t -> t.getCarParts().chassis()).average().orElseThrow();
        return w.activeTeamsIn(s.getId()).stream().mapToDouble(t -> Math.abs(t.getCarParts().chassis() - mean)).sum();
    }
    // As if enough owners had agreed
    private void passAnyway(Game game, World w, Series series, Idea idea) throws Exception {
        Proposal p = w.votes().propose(series.getId(), idea, null, VoteEngine.textFor(w, series.getId(), idea), null);
        var apply = VoteEngine.class.getDeclaredMethod("apply", World.class, Series.class, Proposal.class);
        apply.setAccessible(true);
        apply.invoke(votes(game), w, series, p);
        w.votes().decide(p.id(), Status.PASSED, 10, 10, 7, List.of(), null);
    }

    @Test void anotherTeamNeedsAVoteAndPaysToJoin() throws Exception {
        int passed = 0, refused = 0;
        for(int i = 0; i < 12 && (passed == 0 || refused == 0); i++){
            Game game = start();
            World w = toVotes(game);
            for(Proposal p : List.copyOf(VoteEngine.openVotes(w)))
                votes(game).cast(w, p.id(), false);
            Series series = lowest(w);
            w.changeTeamLimits(series.getId(), w.activeTeamsIn(series.getId()).size(), w.activeTeamsIn(series.getId()).size() + 1);
            long balance = w.playerOrganization().get().getBalance();
            Team rival = w.activeTeamsIn(series.getId()).stream().filter(t -> t.getFirstSeason() < w.upcomingYear()).findFirst().get();
            long theirs = w.organization(rival.getOrganizationId()).getBalance();
            Proposal vote = new PlayerEngine(game.dice()).foundAnother(w, series.getId(), "Vale Juniors", Nationality.GBR, game.names()).orElseThrow();
            if(vote.passed()){
                passed++;
                var fee = w.votes().fees().stream().filter(f -> f.teamId() == vote.teamId()).findFirst().orElseThrow();
                assertEquals(0.1 * w.seriesSize(series.getId()), fee.total(), fee.teams());
                assertEquals(balance - fee.total(), w.playerOrganization().get().getBalance());
                assertEquals(theirs + fee.each(), w.organization(rival.getOrganizationId()).getBalance());
            }
            else {
                refused++;
                assertEquals(balance, w.playerOrganization().get().getBalance());
                assertEquals(1, w.activeTeamsOf(own(w)).size());
                assertThrows(IllegalStateException.class, () -> new PlayerEngine(game.dice()).foundAnother(w, series.getId(), "Vale Juniors", Nationality.GBR, game.names()));
                assertTrue(PlayerEngine.whyNoTeam(w).isEmpty());   // another series can be tried
            }
        }
        assertTrue(passed > 0);
    }

    @Test void staffCanVoteAndSavesKeepTheVotes() throws Exception {
        Game game = start();
        World w = game.requireWorld();
        assertTrue(w.playerRuns(StaffArea.VOTES, own(w)));
        toVotes(game);
        votes(game).propose(w, top(w).getId(), VoteEngine.regulations(w, top(w).getId()).get(0));
        game.autosave();
        game.saves().flush();
        World again = game.saves().load(game.saveName());
        assertEquals(w.votes().proposals(), again.votes().proposals());
        assertEquals(w.votes().fees(), again.votes().fees());
        assertTrue(again.votes().isOpened());
        assertTrue(again.playerRuns(StaffArea.VOTES, own(again)));
        game.runArea(StaffArea.VOTES, false);
        assertTrue(VoteEngine.openVotes(w).isEmpty());
        game.autosave();
        game.saves().flush();
        assertFalse(game.saves().load(game.saveName()).playerRuns(StaffArea.VOTES, own(w)));
        game.finishAdditions();
        game.finishSeason();
        assertTrue(VoteEngine.openVotes(w).isEmpty());
    }

    // A dozen seasons of proposing and voting at random
    @Test void anythingGoes() throws Exception {
        for(int seed = 0; seed < 4; seed++){
            Game game = start();
            World w = game.requireWorld();
            Random random = new Random(seed);
            for(int season = 0; season < 12; season++){
                w.adjustBalance(own(w), Math.max(0, 40_000_000 - w.playerOrganization().get().getBalance()));
                game.finishSeason();
                for(Proposal p : List.copyOf(VoteEngine.openVotes(w)))
                    if(random.nextInt(3) > 0)
                        votes(game).cast(w, p.id(), random.nextBoolean());
                for(Series s : w.allSeries()){
                    VoteViews.ideas(w, s.getId());
                    if(VoteEngine.whyNotPropose(w, s.getId()).isPresent())
                        continue;
                    List<Idea> ideas = new ArrayList<>(VoteEngine.regulations(w, s.getId()));
                    VoteEngine.newTracks(w, s.getId()).forEach(t -> ideas.add(new Idea(Kind.ADD_RACE, t.getId(), null, null)));
                    SeasonCalendars.of(w).races(s.getId()).stream().map(r -> new Idea(Kind.DROP_RACE, r.trackId(), null, null)).filter(i -> VoteEngine.mayPropose(w, s.getId(), i)).forEach(ideas::add);
                    if(!ideas.isEmpty())
                        votes(game).propose(w, s.getId(), ideas.get(random.nextInt(ideas.size())));
                }
                VoteViews.votes(w);
                game.finishAdditions();
                while(game.pause() != Game.Pause.IN_SEASON)
                    game.carryOn();
                NewsViews.news(w, w.currentSeason().get().getYear());
            }
            game.autosave();
            game.saves().flush();
            assertEquals(w.votes().proposals(), game.saves().load(game.saveName()).votes().proposals());
        }
    }

    // A new series never changes what anyone else earns, and is racing the season after
    @Test void newSeriesStartAndRace() throws Exception {
        var start = Class.forName("io.rollingstart.engine.SeriesGenerator").getDeclaredMethod("start", World.class);
        start.setAccessible(true);
        for(int i = 0; i < 6; i++){
            Game game = start();
            World w = toVotes(game);
            if(i % 2 == 0)
                new io.rollingstart.engine.TyreEngine(game.dice(), game.names()).supply(w, lowest(w).getId(), true);
            long threshold = w.organizationDebtThreshold(own(w));
            int already = w.votes().startedSeries().size();
            Series added = (Series) ((java.util.Optional<?>) start.invoke(new io.rollingstart.engine.SeriesGenerator(game.dice(), game.names()), w)).orElseThrow();
            assertEquals(threshold, w.organizationDebtThreshold(own(w)));
            assertEquals(already + 1, w.votes().startedSeries().size());
            assertFalse(((List<?>) VoteViews.votes(w).get("started")).isEmpty());
            if(i == 1)   // the player can be first there, without a vote or a fee
                assertTrue(new PlayerEngine(game.dice()).foundAnother(w, added.getId(), "Vale Firsts", Nationality.GBR, game.names()).isEmpty());
            game.finishAdditions();
            while(game.pause() != Game.Pause.IN_SEASON)
                game.carryOn();
            assertTrue(w.activeTeamsIn(added.getId()).size() >= added.getMinTeams());
            assertTrue(w.currentSeason().get().getCalendars().get(added.getId()).size() >= 6);
            game.finishSeason();
            assertFalse(w.resultsFor(w.currentSeason().get().getYear(), added.getId()).isEmpty());
            NewsViews.news(w, w.currentSeason().get().getYear());
            game.autosave();
            game.saves().flush();
            assertEquals(w.votes().startedSeries(), game.saves().load(game.saveName()).votes().startedSeries());
        }
    }

    @Test void theNormalGameHasNone() throws Exception {
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        game.quickStart("Plain");
        game.finishSeason();
        World w = game.requireWorld();
        assertFalse(w.votes().isOpened());
        game.finishAdditions();
        assertTrue(w.votes().proposals().isEmpty());
        assertTrue(w.votes().fees().isEmpty());
    }
}
