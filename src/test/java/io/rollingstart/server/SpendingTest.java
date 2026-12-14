package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.Development;
import io.rollingstart.DevelopmentArea;
import io.rollingstart.Gender;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.OrganizationFinances;
import io.rollingstart.Powertrain;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
import io.rollingstart.StartingMoney;
import io.rollingstart.Team;
import io.rollingstart.World;
import io.rollingstart.engine.DevelopmentEngine;
import io.rollingstart.engine.DevelopmentEngine.Choice;
import io.rollingstart.engine.DevelopmentEngine.Plan;
import io.rollingstart.engine.PowertrainEngine;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0, Organization mode: spending on cars, facilities and powertrains, and race engineers' pay
public class SpendingTest {
    @TempDir Path dir;
    private final List<Game> games = new ArrayList<>();

    // Vale Motorsport in the top series, running only its spending, with money to spend
    private Game start(Double spec) throws Exception {
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        game.organizationMode("Mine" + games.size(), null, new Game.NewOwner("Robin Vale", 40, Nationality.GBR, Gender.FEMALE, ManagementStyle.NEUTRAL, StartingMoney.WEALTHY));
        World w = game.requireWorld();
        Series top = w.allSeries().stream().min(Comparator.comparingInt(Series::getTier)).get();
        w.changeSpec(top.getId(), spec);
        game.found(top.getId(), "Vale Motorsport", "Vale Racing", Nationality.GBR);
        w.adjustBalance(own(w), 100_000_000);
        w.runArea(StaffArea.SPENDING, true);
        return game;
    }
    private static World toSpending(Game game) throws Exception {
        if(game.pause() == Game.Pause.SPENDING)
            game.carryOn();
        if(game.pause() == Game.Pause.IN_SEASON)
            game.finishSeason();
        game.finishAdditions();
        assertEquals(Game.Pause.SPENDING, game.pause());
        return game.requireWorld();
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
    private static Series series(World w){
        return w.series(team(w).getSeriesId());
    }
    private static Plan everything(World w, long each){
        Map<DevelopmentArea, Long> amounts = new EnumMap<>(DevelopmentArea.class);
        DevelopmentEngine.areas(series(w)).forEach(a -> amounts.put(a, each));
        return new Plan(Map.of(team(w).getId(), amounts), Map.of());
    }

    @Test void spendThenSeeHowItWentThenRace() throws Exception {
        Game game = start(null);
        World w = toSpending(game);
        long balance = w.playerOrganization().get().getBalance();
        assertEquals(false, DecisionViews.spending(w).get("done"));
        List<DevelopmentArea> areas = DevelopmentEngine.areas(series(w));
        assertTrue(areas.containsAll(List.of(DevelopmentArea.AERODYNAMICS, DevelopmentArea.CHASSIS, DevelopmentArea.RELIABILITY, DevelopmentArea.FACILITIES)));
        new DevelopmentEngine(game.dice()).develop(w, everything(w, 500_000));
        long spent = 500_000L * areas.size();
        assertEquals(balance - spent, w.playerOrganization().get().getBalance());
        assertEquals(spent, w.development().spentBy(own(w), w.upcomingYear()));
        assertEquals(areas.size(), w.development().developments().size());
        assertTrue(team(w).getFacilities() > 1.5);
        assertEquals(true, DecisionViews.spending(w).get("done"));
        assertEquals(Game.Pause.SPENDING, game.pause());   // the results wait to be read
        assertThrows(IllegalStateException.class, () -> new DevelopmentEngine(game.dice()).develop(w, everything(w, 1)));   // once a season

        double facilities = team(w).getFacilities(), rating = team(w).getRating();
        List<Development> before = List.copyOf(w.development().developments());
        game.autosave();
        game.saves().flush();
        game.load("Mine1");
        World again = game.requireWorld();
        assertEquals(Game.Pause.SPENDING, game.pause());
        assertTrue(again.development().isDone());
        assertEquals(before, again.development().developments());
        assertEquals(facilities, team(again).getFacilities());
        game.carryOn();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
        assertEquals(rating, again.currentSeason().get().startingTeamRating(team(again).getId()).get().rating());
        assertTrue(again.development().car(team(again).getId(), again.currentSeason().get().getYear()).isPresent());
        Map<String, Object> page = BrowseViews.organization(again, own(again));
        assertEquals(null, page.get("cappedAfter"));   // the money went on cars, and the page says so
    }

    @Test void onlyWhatYouHaveOnWhatYouHave() throws Exception {
        Game started = start(0.0);
        while(DevelopmentEngine.areas(series(toSpending(started))).contains(DevelopmentArea.AERODYNAMICS))   // the owners voted to build their own
            started = start(0.0);
        Game game = started;
        World w = game.requireWorld();
        DevelopmentEngine engine = new DevelopmentEngine(game.dice());
        assertFalse(DevelopmentEngine.areas(series(w)).contains(DevelopmentArea.AERODYNAMICS));   // a spec series
        assertFalse(DevelopmentEngine.areas(series(w)).contains(DevelopmentArea.CHASSIS));
        long id = team(w).getId(), other = w.teams().stream().filter(t -> t.getOrganizationId() != own(w)).findFirst().get().getId();
        for(Plan wrong : List.of(new Plan(Map.of(id, Map.of(DevelopmentArea.AERODYNAMICS, 1L)), Map.of()), new Plan(Map.of(other, Map.of(DevelopmentArea.FACILITIES, 1L)), Map.of()),
                new Plan(Map.of(id, Map.of(DevelopmentArea.FACILITIES, -1L)), Map.of()), new Plan(Map.of(id, Map.of(DevelopmentArea.FACILITIES, DevelopmentEngine.available(w, own(w)) + 1)), Map.of()),
                new Plan(Map.of(), Map.of(series(w).getId(), new Choice(null, 0)))))
            assertThrows(IllegalArgumentException.class, () -> engine.develop(w, wrong));
        assertFalse(w.development().isDone());
        assertTrue(((List<?>) DecisionViews.spending(w).get("powertrains")).isEmpty());
    }

    @Test void buildBuyAndStop() throws Exception {
        Game game = start(null);
        World w = toSpending(game);
        long series = series(w).getId();
        if(DevelopmentEngine.builtBy(w, series, own(w)) != null){   // the dice had them building from the first day: buy first
            long any = PowertrainEngine.suppliersFor(w, series(w), own(w)).get(0).getId();
            new DevelopmentEngine(game.dice()).develop(w, new Plan(Map.of(), Map.of(series, new Choice(any, 0))));
            toSpending(game);
        }
        DecisionViews.spending(w);
        new DevelopmentEngine(game.dice()).develop(w, new Plan(Map.of(), Map.of(series, new Choice(null, 1_000_000))));
        Powertrain built = DevelopmentEngine.builtBy(w, series, own(w));
        assertEquals(built.getId(), team(w).getPowertrainId().get());
        assertEquals(DevelopmentArea.POWERTRAIN, w.development().developments().get(w.development().developments().size() - 1).area());
        toSpending(game);
        assertEquals(built, DevelopmentEngine.builtBy(w, series, own(w)));   // never stops on its own while you decide
        OrganizationFinances settled = w.financesFor(own(w), w.upcomingYear() - 1).get();
        assertEquals(1, settled.powertrains().size());
        assertTrue(DecisionViews.car(w, team(w)).stream().anyMatch(a -> a.get("code").equals("POWERTRAIN") && a.get("change") != null));
        Powertrain next = PowertrainEngine.suppliersFor(w, series(w), own(w)).get(0);
        assertNotEquals(built, next);
        new DevelopmentEngine(game.dice()).develop(w, new Plan(Map.of(), Map.of(series, new Choice(next.getId(), 0))));
        assertFalse(built.isActive());
        assertEquals(next.getId(), team(w).getPowertrainId().get());
        w.activeTeamsIn(series).forEach(t -> assertTrue(w.powertrain(t.getPowertrainId().get()).isActive()));
        DecisionViews.spending(w);
        game.carryOn();
        assertEquals(Game.Pause.IN_SEASON, game.pause());
    }

    // Always the same amounts, in a series where everyone else spends less, over many springs
    @Test void moneyHelpsButPromisesNothing() throws Exception {
        Game game = start(null);
        World w = toSpending(game);
        int better = 0, seasons = 14;
        for(int i = 0; i < seasons; i++){
            double before = team(w).getCarParts().aerodynamics(), average = w.activeTeamsIn(series(w).getId()).stream().mapToDouble(t -> t.getCarParts().aerodynamics()).average().getAsDouble();
            new DevelopmentEngine(game.dice()).develop(w, everything(w, 1_500_000));
            double after = w.activeTeamsIn(series(w).getId()).stream().mapToDouble(t -> t.getCarParts().aerodynamics()).average().getAsDouble();
            assertEquals(average + 0.07 * (1.5 - average), after, 0.05);   // nobody's spending makes the whole series faster
            if(team(w).getCarParts().aerodynamics() - before > 0.07 * (1.5 - before))
                better++;
            w.adjustBalance(own(w), 20_000_000);
            toSpending(game);
        }
        assertTrue(better >= seasons / 2, better + " of " + seasons);
        assertTrue(team(w).getFacilities() > 1.8);
    }

    @Test void yourStaffSpendUnlessYouDo() throws Exception {
        Game game = start(null);
        World w = game.requireWorld();
        toSpending(game);
        game.runArea(StaffArea.SPENDING, false);   // handed over halfway: they spend and the season starts
        assertEquals(Game.Pause.IN_SEASON, game.pause());
        int year = w.currentSeason().get().getYear();
        assertTrue(w.development().spentBy(own(w), year) > 0);
        assertTrue(w.organizations().stream().filter(o -> w.development().spentBy(o.getId(), year) > 0).count() > 5);
    }

    @Test void engineersArePaid() throws Exception {
        Game game = start(null);
        World w = game.requireWorld();
        int year = w.currentSeason().get().getYear();
        w.engineers().contracts().forEach(c -> assertTrue(c.salary() > 0));
        long salaries = w.engineers().salaries(team(w).getId(), year);
        game.finishSeason();
        assertEquals(salaries, w.financesFor(own(w), year).get().teams().get(0).engineerSalaries());
    }

    @Test void engineersAskLessAtTeamsWithMoreSeats() throws Exception {
        World w = toSpending(start(null));
        Series s = series(w);
        long engineer = w.engineers().of(team(w).getId(), w.upcomingYear()).get(0).getId(), id = team(w).getId();
        assertEquals(2, s.seatsPerTeam());
        long full = w.engineers().ask(engineer, id), least = w.engineers().leastPay(id);
        var cars = Series.class.getDeclaredField("carsPerTeam");
        cars.setAccessible(true);
        cars.set(s, 4);
        assertEquals(full / 2.0, w.engineers().ask(engineer, id), 100);
        assertEquals(least / 2.0, w.engineers().leastPay(id), 100);
        cars.set(s, 1);
        assertEquals(full, w.engineers().ask(engineer, id));   // a lone car doesn't pay double
        cars.set(s, 2);
    }

    @Test void lowerSeriesOfAReadyMadeUniverseAreSpec() throws Exception {
        World w = start(null).requireWorld();
        for(Series s : w.allSeries()){
            assertEquals(!s.isTopTier(), s.isSpec());
            assertEquals(!s.isTopTier(), w.activePowertrainsIn(s.getId()).isEmpty());
        }
        Game plain = new Game(new SaveManager(dir));
        games.add(plain);
        plain.quickStart("Plain");
        assertTrue(plain.requireWorld().allSeries().stream().noneMatch(Series::isSpec));
    }

    // About half a star (0.05) a driver over three years for $75k a year where rivals spend $20k
    @Test void facilitiesAreWorthBuying() {
        var rules = io.rollingstart.SpendingRules.defaults();
        double ours = 0, theirs = 0, gained = 0;
        for(int year = 0; year < 3; year++){
            ours += rules.facilitiesGain() * rules.bought(75_000, 500_000) * 0.86 - rules.facilitiesFade() * ours;
            theirs += rules.facilitiesGain() * rules.bought(20_000, 500_000) * 0.86 - rules.facilitiesFade() * theirs;
            gained += Math.min(rules.facilitiesMost(), rules.facilitiesBonus() * (ours - theirs));
        }
        assertEquals(0.05, gained, 0.01);
        var early = new io.rollingstart.SpendingRules(0.07, 0.2, 0.15, 0.1, 2.2, 0.65, 0.6, 1.3, 0.2, 0.08, 0.12, 0.03, rules.styleShares(), 0.75, 1, 0.02, 0.02, 2.5, 0.6, 0.05, 0.35, 0);
        assertEquals(rules, early);   // a test career from before gets them too
    }

    @Test void theCommissionersGameHasNoneOfIt() throws Exception {
        Game game = new Game(new SaveManager(dir));
        games.add(game);
        game.quickStart("Plain");
        World w = game.requireWorld();
        game.finishSeason();
        assertTrue(w.allFinances().stream().flatMap(f -> f.teams().stream()).allMatch(t -> t.engineerSalaries() == 0));
        assertTrue(w.engineers().contracts().stream().allMatch(c -> c.salary() == 0));
        assertTrue(w.teams().stream().allMatch(t -> t.getFacilities() == 1.5));
    }
}
