package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.rollingstart.engine.PowertrainEngine;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class CarPartsTest {
    private static final CarRules RULES = CarRules.defaults();

    private static PowertrainEngine engine(int seed){
        return new PowertrainEngine(new RandomDiceRoller(new Random(seed)));
    }

    @Nested class Parts {
        @Test void everyRatingSplitsIntoPartsThatGiveItBack(){
            for(int hundredths = 50; hundredths <= 250; hundredths++)
                for(TrackAdjustments strengths : List.of(TestWorld.NEUTRAL, new TrackAdjustments(0.3, -0.3), new TrackAdjustments(-0.3, 0.2), new TrackAdjustments(-0.1, -0.2))){
                    double rating = hundredths / 100.0;
                    CarParts parts = RULES.partsFor(rating, strengths, 1.5, 1.5);
                    assertEquals(rating, Math.round(RULES.rating(parts, 1.5) * 100.0) / 100.0, 1e-9, rating + " " + parts);
                }
        }
        @Test void trackStrengths(){
            TrackAdjustments aero = RULES.trackStrengths(new CarParts(1.9, 1.5, 1.5)), chassis = RULES.trackStrengths(new CarParts(1.5, 1.9, 1.5));
            assertEquals(0.10, aero.getAdjustment(TrackType.OVAL));
            assertEquals(-0.08, aero.getAdjustment(TrackType.STREET));
            assertEquals(0.08, chassis.getAdjustment(TrackType.STREET));
            assertEquals(0.02, chassis.getAdjustment(TrackType.ROAD));
            assertEquals(0.3, RULES.trackStrengths(new CarParts(3, 0, 1.5)).getAdjustment(TrackType.OVAL));   // capped
        }
        @Test void reliabilityMovesTheBreakdownOdds(){
            assertEquals(1, RULES.breakdownFactor(1.5, 1.5, 1.5));
            assertTrue(RULES.breakdownFactor(2, 1.5, 1.5) < 1);
            assertEquals(RULES.breakdownFactor(2, 1, 1.5), RULES.breakdownFactor(1, 2, 1.5));   // half the powertrain's
            RaceRules race = RaceRules.defaults();
            assertEquals(FinishStatus.DNF_CLASSIFIED, race.statusFor(10, 300, 1));
            assertEquals(FinishStatus.FINISHED, race.statusFor(10, 300, 0.5));
            assertEquals(FinishStatus.DNF_CLASSIFIED, race.statusFor(14, 300, 1.5));
            assertEquals(FinishStatus.DSQ, race.statusFor(2, 300, 5));
        }
        @Test void validation(){
            assertThrows(IllegalArgumentException.class, () -> new CarParts(3.1, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> new CarRules(0.5, 0.5, 0.3, 0.25, 0.2, 2.5, 0.5, 3, 5, 0.25, 0.03, 0.3, 0.15, 0.15, 0.15, 0.3, 0.35, 0.35, 3));
        }
    }

    @Nested class Powertrains {
        @Test void theFirstOnesKeepEveryCarsSpeed(){
            TestWorld w = new TestWorld();
            List<Double> before = w.teams.stream().map(Team::getRating).toList();
            engine(1).arrange(w.world);
            assertEquals(before, w.teams.stream().map(Team::getRating).toList());
            List<Powertrain> made = w.world.activePowertrainsIn(w.formula.getId());
            assertEquals(2, made.size());   // three teams: the independent supplier and one maker
            assertEquals(1.5, made.get(0).getPerformance());
            assertTrue(made.get(0).isIndependent());
            long maker = made.get(1).getOrganizationId().get();
            for(Team team : w.teams){
                assertTrue(team.getPowertrainId().isPresent());
                if(team.getOrganizationId() == maker)
                    assertEquals(made.get(1).getId(), team.getPowertrainId().get());
            }
        }
        @Test void aNewSupplierIsWorthWhatItGives(){
            TestWorld w = new TestWorld();
            Powertrain average = w.world.addPowertrain(w.formula.getId(), null, 1.5, 1.5);
            Powertrain strong = w.world.addPowertrain(w.formula.getId(), w.o(1), 2.0, 1.0);
            w.world.supplyTeam(w.t(0), average.getId());
            assertEquals(1.5, w.teams.get(0).getRating());
            w.world.supplyTeam(w.t(0), strong.getId());
            assertEquals(1.65, w.teams.get(0).getRating());
            w.world.retirePowertrain(strong.getId());
            assertEquals(1.65, w.teams.get(0).getRating());
            assertTrue(w.teams.get(0).getPowertrainId().isEmpty());
            assertThrows(IllegalStateException.class, () -> w.world.supplyTeam(w.t(0), strong.getId()));
        }
        @Test void sellersRaceInTheSeries(){
            TestWorld w = new TestWorld();
            Organization outsider = w.world.addOrganization("Outsider", ManagementStyle.NEUTRAL, 1_000_000);
            assertThrows(IllegalStateException.class, () -> w.world.addPowertrain(w.formula.getId(), outsider.getId(), 1.5, 1.5));
            w.world.addPowertrain(w.formula.getId(), w.o(0), 1.5, 1.5);
            assertThrows(IllegalStateException.class, () -> w.world.addPowertrain(w.formula.getId(), w.o(0), 1.5, 1.5));
        }
        @Test void goingElectricReplacesEveryone(){
            TestWorld w = new TestWorld();
            engine(1).arrange(w.world);
            long maker = w.world.activePowertrainsIn(w.formula.getId()).get(1).getOrganizationId().get();
            w.world.changeElectric(w.formula.getId(), true);
            engine(2).arrange(w.world);
            List<Powertrain> now = w.world.activePowertrainsIn(w.formula.getId());
            assertEquals(2, now.size());
            assertTrue(now.stream().allMatch(Powertrain::isElectric));
            assertEquals(maker, now.get(1).getOrganizationId().get());   // the same makers, starting over
            assertEquals(2, w.world.powertrainsOf(w.formula.getId()).stream().filter(p -> !p.isActive()).count());
        }
        @Test void specSeriesHaveNone(){
            TestWorld w = new TestWorld();
            engine(1).arrange(w.world);
            w.world.changeSpec(w.formula.getId(), 0.25);
            assertTrue(w.world.activePowertrainsIn(w.formula.getId()).isEmpty());
            assertTrue(w.teams.stream().allMatch(t -> t.getPowertrainId().isEmpty()));
            engine(1).arrange(w.world);
            assertTrue(w.world.activePowertrainsIn(w.formula.getId()).isEmpty());
            assertThrows(IllegalStateException.class, () -> w.world.addPowertrain(w.formula.getId(), null, 1.5, 1.5));
            w.signFullGrid();
            Season season = w.start(1);
            assertEquals(1, w.world.carRating(season, w.t(0), w.formula.getId()).breakdownFactor());
        }
        @Test void seasonsRememberTheCar(){
            TestWorld w = new TestWorld();
            engine(1).arrange(w.world);
            w.signFullGrid();
            Season season = w.start(1);
            assertEquals(w.teams.get(0).getPowertrainId().get(), season.startingTeamRating(w.t(0)).get().powertrainId());
            assertFalse(season.startingTeamRating(w.t(0)).get().breakdownFactor() <= 0);
        }
    }

    // Who starts and stops building: money, customers and the owner's style (2.0)
    @Nested class Makers {
        // Every condition certain, nothing left to chance: quits in debt or after one season without a customer
        private Rules certain(double newMaker){
            Rules d = Rules.defaults();
            return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(), d.market(), d.economy(),
                d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame(), new CarRules(0.35, 0.35, 0.30, 0.25, 0.20, 2.5, 0.5, 3, 5, newMaker, 0, 0.3, 0, 0.15, 0.15, 0.30, 1, 1, 1));
        }
        // One season with organization 0 building; team 1 buys from it or not; the offseason at step 4
        private TestWorld afterASeason(double newMaker, boolean customer){
            TestWorld w = new TestWorld(certain(newMaker));
            Powertrain average = w.world.addPowertrain(w.formula.getId(), null, 1.5, 1.5);
            Powertrain built = w.world.addPowertrain(w.formula.getId(), w.o(0), 1.5, 1.5);
            w.world.supplyTeam(w.t(0), built.getId());
            w.world.supplyTeam(w.t(1), customer ? built.getId() : average.getId());
            w.world.supplyTeam(w.t(2), average.getId());
            w.signFullGrid();
            w.start(1);
            w.runRound(0, 1, 2, 3, 4, 5);
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(4);
            return w;
        }
        private void balance(TestWorld w, long organizationId, long target){
            w.world.adjustBalance(organizationId, target - w.world.organization(organizationId).getBalance());
        }
        private List<Long> makers(TestWorld w){
            return w.world.activePowertrainsIn(w.formula.getId()).stream().flatMap(p -> p.getOrganizationId().stream()).toList();
        }
        @Test void aMakerWithMoneyAndACustomerCarriesOn(){
            TestWorld w = afterASeason(1, true);
            engine(1).arrange(w.world);
            assertEquals(List.of(w.o(0)), makers(w));
        }
        @Test void aMakerInDebtStops(){
            TestWorld w = afterASeason(0, true);
            balance(w, w.o(0), -1);
            engine(1).arrange(w.world);
            assertTrue(makers(w).isEmpty());
            assertTrue(w.teams.stream().allMatch(t -> w.world.powertrain(t.getPowertrainId().get()).isIndependent()));
        }
        @Test void aMakerNobodyBuysFromStops(){
            TestWorld w = afterASeason(0, false);
            engine(1).arrange(w.world);
            assertTrue(makers(w).isEmpty());
        }
        @Test void onlyOrganizationsOutOfDebtStart(){
            TestWorld w = afterASeason(1, false);   // organization 0 stops, and can't start again at once
            balance(w, w.o(1), -1);
            engine(1).arrange(w.world);
            assertEquals(List.of(w.o(2)), makers(w));
            TestWorld broke = afterASeason(1, false);
            balance(broke, broke.o(1), -1);
            balance(broke, broke.o(2), -1);
            engine(1).arrange(broke.world);
            assertTrue(makers(broke).isEmpty());
        }
        @Test void anElectricSeriesLosesItsMakersInDebt(){
            TestWorld w = afterASeason(0, true);
            balance(w, w.o(0), -1);
            w.world.changeElectric(w.formula.getId(), true);
            engine(1).arrange(w.world);
            assertTrue(makers(w).isEmpty());
        }
        @Test void bigSpendersStartMoreOften(){
            int reckless = 0;
            for(int seed = 0; seed < 200; seed++){
                World world = new World(Rules.defaults(), 2026);
                long pyramid = world.addPyramid("P", 1).getID();
                long scoring = world.addScoringSystem("S", List.of(3, 2, 1), 0, 0, 1).getId();
                long series = world.addSeries("Series", pyramid, 1, 2, Math.max(3, world.getRules().universe().minTeamsFloor()), 12, scoring, new RaceLength(RaceLength.Kind.LAPS, 10)).getId();
                long spender = world.addOrganization("Spender", ManagementStyle.RECKLESS, 1).getId();
                long saver = world.addOrganization("Saver", ManagementStyle.STINGY, 1).getId();
                for(int i = 0; i < 4; i++)
                    world.addStartingTeam("T" + i, series, i % 2 == 0 ? spender : saver, Nationality.GBR, 1.5, TestWorld.NEUTRAL);
                engine(seed).arrange(world);
                if(world.activePowertrainsIn(series).get(1).getOrganizationId().get() == spender)
                    reckless++;
            }
            assertTrue(reckless > 140, reckless + " of 200");   // 130 to 25
        }
    }

    @Nested class Money {
        private OrganizationFinances settle(TestWorld w, long organizationId){
            Map<Long, Long> none = new java.util.HashMap<>();
            w.world.activeTeamsOf(organizationId).forEach(t -> none.put(t.getId(), 0L));
            return w.world.settleSeasonFinances(organizationId, none);
        }
        // Team 1's organization builds; team 0 buys from it and team 2 from the independent supplier
        @Test void makersArePaidByTheSeriesAndTheBuyers(){
            TestWorld w = new TestWorld();
            Powertrain average = w.world.addPowertrain(w.formula.getId(), null, 1.5, 1.5);
            Powertrain built = w.world.addPowertrain(w.formula.getId(), w.o(1), 1.6, 1.5);
            w.world.supplyTeam(w.t(0), built.getId());
            w.world.supplyTeam(w.t(1), built.getId());
            w.world.supplyTeam(w.t(2), average.getId());
            w.signFullGrid();
            w.start(1);
            w.runRound(0, 1, 2, 3, 4, 5);
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            long threshold = w.world.debtThreshold(w.t(0)), price = Math.round(threshold * 0.15);
            long running = w.world.getRules().economy().runningCosts(threshold, w.formula.getCarsPerTeam()) - price;
            OrganizationFinances buyer = settle(w, w.o(0)), maker = settle(w, w.o(1)), independent = settle(w, w.o(2));
            assertEquals(price, buyer.teams().get(0).powertrainCost());
            assertEquals(running, buyer.teams().get(0).runningCosts());   // together what running costs were
            assertTrue(buyer.powertrains().isEmpty());
            assertEquals(0, maker.teams().get(0).powertrainCost());
            assertEquals(List.of(new PowertrainFinances(built.getId(), price, 1, price, 2 * price)), maker.powertrains());
            assertEquals(maker.teams().get(0).net(), maker.net());   // paid price + sale - 2 x price
            assertEquals(price, independent.teams().get(0).powertrainCost());
            World loaded = World.restore(w.world.toSave());
            assertEquals(w.world.financesOf(w.o(1)), loaded.financesOf(w.o(1)));
        }
        @Test void seasonsBeforePowertrainsCostWhatTheyDid(){
            OrganizationFinances old = new Gson().fromJson("{\"id\":0,\"organizationId\":0,\"season\":2026,\"teams\":[{\"teamId\":0,\"tierIncome\":100,\"runningCosts\":40}],\"subsidiesPaid\":0,\"closingBalance\":60}", OrganizationFinances.class);
            assertEquals(60, old.net());
            assertTrue(old.powertrains().isEmpty());
        }
    }

    @Nested class Saves {
        @Test void roundTrip(){
            TestWorld w = new TestWorld();
            w.world.changeElectric(w.formula.getId(), true);
            engine(3).arrange(w.world);
            w.signFullGrid();
            w.start(1);
            World loaded = World.restore(w.world.toSave());
            assertEquals(new Gson().toJson(w.world.toSave()), new Gson().toJson(loaded.toSave()));
            assertTrue(loaded.series(w.formula.getId()).isElectric());
            assertEquals(w.teams.get(1).getCarParts(), loaded.team(w.t(1)).getCarParts());
        }
        @Test void olderSavesKeepTheirCarsSpeed(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            Gson gson = new Gson();
            JsonObject old = gson.toJsonTree(w.world.toSave()).getAsJsonObject();
            old.addProperty("format", 17);
            old.remove("powertrains");
            old.getAsJsonObject("rules").remove("car");
            JsonObject team = old.getAsJsonArray("teams").get(0).getAsJsonObject();
            for(String key : List.of("aerodynamics", "chassis", "reliability", "powertrainId"))
                old.getAsJsonArray("teams").forEach(t -> t.getAsJsonObject().remove(key));
            team.addProperty("rating", 1.83);
            team.addProperty("ovalAdjustment", 0.2);
            team.addProperty("streetAdjustment", -0.2);
            SaveUpgrades.upgrade(old, gson);
            World loaded = World.restore(gson.fromJson(old, WorldSave.class));
            assertEquals(WorldSave.FORMAT, old.get("format").getAsInt());
            assertEquals(1.83, loaded.team(0).getRating());
            assertNotEquals(0, loaded.team(0).getTrackAdjustments().getAdjustment(TrackType.OVAL));
            assertEquals(1, loaded.currentSeason().get().startingTeamRating(0).get().breakdownFactor());   // the season under way is as it was
            assertTrue(loaded.powertrains().isEmpty());
            assertEquals(CarRules.defaults(), loaded.getRules().car());
        }
    }
}
