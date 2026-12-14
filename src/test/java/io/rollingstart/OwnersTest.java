package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.OwnerEngine;
import io.rollingstart.engine.SeasonRunner;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 2.0: the people who own organizations
public class OwnersTest {
    private static final int NEXT = TestWorld.YEAR + 1;

    private static Rules with(OwnerRules owners){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(), d.market(), d.economy(),
            d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame(), d.car(), d.pit(), d.engineers(), d.events(), owners);
    }
    // Nothing left to chance: these happen always (1) or never (0)
    private static OwnerRules rules(double heir, double rescue, double distress, double offer, double take, double driver){
        return new OwnerRules(35, 60, 65, 85, heir, 1, java.util.Collections.nCopies(8, rescue), distress, offer, offer, 1, java.util.Collections.nCopies(8, take), 0, 0.5, 2, 0.1, 2, 1, driver);
    }
    private static OwnerEngine engine(int seed){
        return new OwnerEngine(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES);
    }
    private static Owner give(TestWorld w, int organization, int age, long fortune){
        Owner o = w.world.owners().add("Pat Smith " + organization, TestWorld.YEAR - age, Nationality.GBR, Gender.FEMALE, null, fortune);
        w.world.owners().start(o.getId(), w.o(organization), Ownership.Start.FIRST);
        return o;
    }
    // Owners of these ages, then one season, up to offseason step 3 (its money settled)
    private static TestWorld afterASeason(OwnerRules rules, long fortune, int... ages){
        TestWorld w = new TestWorld(with(rules));
        w.signFullGrid();
        for(int i = 0; i < 3; i++)
            give(w, i, ages[Math.min(i, ages.length - 1)], fortune);
        w.start(1);
        w.runRound(0, 1, 2, 3, 4, 5);
        w.world.closeSeason(new FixedDiceRoller());
        w.toStep(3);
        return w;
    }
    private static void owe(TestWorld w, int organization, long debt){
        w.world.adjustBalance(w.o(organization), -debt - w.world.organization(w.o(organization)).getBalance());
    }

    @Nested class Model {
        @Test void oneOrganizationEach(){
            TestWorld w = new TestWorld();
            Owner o = give(w, 0, 50, 0);
            Owners owners = w.world.owners();
            assertThrows(IllegalStateException.class, () -> owners.start(o.getId(), w.o(1), Ownership.Start.FIRST));
            Owner other = owners.add("Other", 1980, Nationality.GBR, Gender.MALE, null, 0);
            assertThrows(IllegalStateException.class, () -> owners.start(other.getId(), w.o(0), Ownership.Start.FIRST));
            assertTrue(owners.isOwner(o.getId()));
            assertFalse(owners.isOwner(other.getId()));
            assertEquals(ManagementStyle.NEUTRAL, owners.styleOf(o.getId()).get());
        }
        @Test void agesAreChecked(){
            Owners owners = new TestWorld().world.owners();
            owners.add("Young", TestWorld.YEAR - 18, Nationality.GBR, Gender.MALE, null, 0);
            owners.add("Old", TestWorld.YEAR - 84, Nationality.GBR, Gender.MALE, null, 0);
            assertThrows(IllegalArgumentException.class, () -> owners.add("Child", TestWorld.YEAR - 17, Nationality.GBR, Gender.MALE, null, 0));
            assertThrows(IllegalArgumentException.class, () -> owners.add("Retired", TestWorld.YEAR - 85, Nationality.GBR, Gender.MALE, null, 0));
        }
        @Test void activeDriversCantOwn(){
            TestWorld w = afterASeason(rules(0, 0, 0, 0, 0, 0), 0, 50);
            assertThrows(IllegalStateException.class, () -> w.world.owners().addFormerDriver(w.d(0), 0));
            w.world.retireDriver(w.d(0));
            Owner o = w.world.owners().addFormerDriver(w.d(0), 100);
            assertEquals(w.drivers.get(0).getName(), o.getName());
            assertThrows(IllegalStateException.class, () -> w.world.owners().addFormerDriver(w.d(0), 100));
            assertThrows(IllegalStateException.class, () -> w.world.owners().describe(o.getId(), "Someone else", 1990, Nationality.ITA));
        }
        @Test void anOwnerIsntAnEngineer(){
            TestWorld w = afterASeason(rules(0, 0, 0, 0, 0, 0), 0, 50);
            w.world.retireDriver(w.d(0));
            Owner o = w.world.owners().addFormerDriver(w.d(0), 5_000_000);
            w.world.owners().sell(w.o(0), o.getId(), 1_000_000, Ownership.End.SOLD, ManagementStyle.STINGY);
            w.toStep(10);
            for(int i = 0; i < 6; i++)
                if(i != 0)
                    w.signRace(w.d(i), w.t(i / 2), 1);
            w.toStep(11);
            assertThrows(IllegalStateException.class, () -> w.world.engineers().addFormerDriver(w.d(0), 1, 1));
        }
        @Test void theCommissionerCanChangeThem(){
            TestWorld w = new TestWorld();
            Owner o = give(w, 0, 50, 0);
            w.world.owners().describe(o.getId(), " Real Person ", TestWorld.YEAR - 70, Nationality.ITA);
            assertEquals("Real Person", o.getName());
            assertEquals(70, o.ageIn(TestWorld.YEAR));
            assertEquals(Nationality.ITA, o.getNationality());
            assertThrows(IllegalArgumentException.class, () -> w.world.owners().describe(o.getId(), "X", TestWorld.YEAR - 10, Nationality.ITA));
            assertThrows(IllegalArgumentException.class, () -> w.world.owners().describe(o.getId(), "X", TestWorld.YEAR - 90, Nationality.ITA));
            assertThrows(IllegalArgumentException.class, () -> w.world.owners().describe(o.getId(), "  ", TestWorld.YEAR - 50, Nationality.ITA));
        }
        @Test void moneyOutIsPartOfTheProfit(){
            TestWorld w = afterASeason(rules(0, 0, 0, 0, 0, 0), 1_000_000, 50);
            Owners owners = w.world.owners();
            long profit = w.world.financesFor(w.o(0), TestWorld.YEAR).get().net(), balance = w.orgs.get(0).getBalance();
            assertTrue(profit > 0);
            assertEquals(profit / 2, owners.mostOut(w.o(0)));
            assertThrows(IllegalArgumentException.class, () -> owners.takeOut(w.o(0), profit / 2 + 1));
            owners.takeOut(w.o(0), profit / 2);
            assertEquals(0, owners.mostOut(w.o(0)));   // once
            assertEquals(balance - profit / 2, w.orgs.get(0).getBalance());
            assertEquals(1_000_000 + profit / 2, owners.owner(0).getFortune());
            assertThrows(IllegalArgumentException.class, () -> owners.putIn(w.o(0), 1_000_001 + profit / 2));
            owners.putIn(w.o(0), 1_000_000);
            assertEquals(1_000_000 - profit / 2, owners.transferred(w.o(0), TestWorld.YEAR));
            owe(w, 1, 1);
            assertEquals(0, owners.mostOut(w.o(1)));   // nothing while in debt
        }
        @Test void retirementIsCertainAtTheLimit(){
            OwnerRules r = OwnerRules.defaults();
            assertEquals(0, r.retirementChance(64));
            assertTrue(r.retirementChance(65) > 0 && r.retirementChance(65) < r.retirementChance(75));
            assertEquals(1, r.retirementChance(85));
        }
    }

    @Nested class Years {
        @Test void everyOrganizationGetsOneWithItsStyle(){
            TestWorld w = new TestWorld();
            engine(1).fillGaps(w.world);
            for(Organization org : w.orgs){
                Ownership o = w.world.owners().currentOf(org.getId()).get();
                assertEquals(TestWorld.YEAR, o.startSeason());
                assertEquals(ManagementStyle.NEUTRAL, org.getManagementStyle());
                int age = w.world.owners().owner(o.ownerId()).ageIn(TestWorld.YEAR);
                assertTrue(age >= 35 && age <= 70);
            }
            engine(2).fillGaps(w.world);
            assertEquals(3, w.world.owners().all().size());
        }
        @Test void anHeirTakesTheNameAndTheMoney(){
            TestWorld w = afterASeason(rules(1, 0, 0, 0, 0, 0), 700, 84, 50);   // 85 next season
            engine(1).arrange(w.world);
            Owners owners = w.world.owners();
            Ownership before = owners.of(w.o(0)).get(0), now = owners.currentOf(w.o(0)).get();
            assertEquals(Ownership.End.RETIRED, before.ended());
            assertEquals(TestWorld.YEAR, before.endSeason());
            assertEquals(NEXT, now.startSeason());
            assertEquals(Ownership.Start.INHERITED, now.start());
            Owner heir = owners.owner(now.ownerId());
            assertEquals(before.ownerId(), heir.getParentId().get());
            assertEquals(700, heir.getFortune());
            assertEquals(0, owners.owner(before.ownerId()).getFortune());
            assertTrue(heir.ageIn(NEXT) >= 18 && heir.ageIn(NEXT) <= 62);
            assertEquals(ManagementStyle.NEUTRAL, w.orgs.get(0).getManagementStyle());
            assertEquals(1, owners.of(w.o(1)).size());
            assertEquals(before, owners.ofIn(w.o(0), TestWorld.YEAR).get());
            assertEquals(now, owners.ofIn(w.o(0), NEXT).get());
        }
        @Test void otherwiseItsSold(){
            TestWorld w = afterASeason(rules(0, 0, 0, 0, 0, 0), 700, 84, 50);
            long balance = w.orgs.get(0).getBalance();
            engine(1).arrange(w.world);
            Ownership now = w.world.owners().currentOf(w.o(0)).get();
            assertEquals(Ownership.Start.BOUGHT, now.start());
            assertEquals(balance + 2 * w.world.organizationDebtThreshold(w.o(0)), now.price());
            assertEquals(700 + now.price(), w.world.owners().owner(0).getFortune());
            assertEquals(balance, w.orgs.get(0).getBalance());   // the buyer pays the owner, not the organization
        }
        @Test void anOwnerPaysToKeepTheirTeams(){
            TestWorld w = afterASeason(rules(0, 1, 0, 0, 0, 0), 2_000_000, 50);
            owe(w, 0, 1_500_000);
            engine(1).arrange(w.world);
            assertEquals(0, w.orgs.get(0).getBalance());
            assertEquals(500_000, w.world.owners().owner(0).getFortune());
            assertTrue(w.world.owners().currentOf(w.o(0)).get().start() == Ownership.Start.FIRST);
        }
        @Test void orSomeoneBuysItInDebt(){
            TestWorld w = afterASeason(rules(0, 1, 1, 0, 0, 0), 100, 50);   // can't pay
            owe(w, 0, 1_500_000);
            engine(1).arrange(w.world);
            assertEquals(0, w.orgs.get(0).getBalance());
            assertEquals(Ownership.Start.RESCUED, w.world.owners().currentOf(w.o(0)).get().start());
            assertEquals(Ownership.End.SOLD_IN_DEBT, w.world.owners().of(w.o(0)).get(0).ended());
        }
        @Test void orItClosesAndTheyGo(){
            TestWorld w = afterASeason(rules(0, 0, 0, 0, 0, 0), 100, 50);
            owe(w, 0, 1_500_000);
            engine(1).arrange(w.world);
            w.toStep(4);
            w.world.foldTeam(w.t(0));
            Ownership last = w.world.owners().of(w.o(0)).get(0);
            assertEquals(Ownership.End.CLOSED, last.ended());
            assertEquals(TestWorld.YEAR, last.endSeason());
            assertFalse(w.world.owners().isOwner(0));
            assertEquals(ManagementStyle.NEUTRAL, w.world.owners().styleOf(0).get());
        }
        // An older save opened after the cuts: its owners start next season, but it can still be shut down
        @Test void gonePastTheirFirstSeason(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.runRound(0, 1, 2, 3, 4, 5);
            w.world.closeSeason(new FixedDiceRoller());
            w.toStep(4);
            engine(1).fillGaps(w.world);
            w.world.shutDownOrganization(w.o(0));
            Ownership o = w.world.owners().of(w.o(0)).get(0);
            assertEquals(NEXT, o.startSeason());
            assertEquals(TestWorld.YEAR, o.endSeason());
            assertTrue(w.world.owners().ofIn(w.o(0), TestWorld.YEAR).isEmpty());
        }
        @Test void aRetiredDriverWhoCanAffordItBuysIt(){
            TestWorld w = afterASeason(rules(0, 0, 1, 0, 0, 1), 0, 50);
            owe(w, 0, 500_001);
            w.world.retireDriver(w.d(0));   // earned one season's minimum salary: too little
            engine(1).arrange(w.world);
            assertTrue(w.world.owners().formerDriver(w.d(0)).isEmpty());

            TestWorld rich = new TestWorld(with(rules(0, 0, 0, 1, 0, 1)));
            rich.world.adjustBalance(rich.o(0), -10_000_000);
            rich.world.addSeatContract(rich.d(0), rich.t(0), ContractType.RACE, TestWorld.YEAR, TestWorld.salaries(1, 9_000_000), false, false, java.util.Optional.empty());
            for(int i = 1; i < 6; i++)
                rich.signRace(rich.d(i), rich.t(i / 2), 1);
            for(int i = 0; i < 3; i++)
                give(rich, i, 50, 0);
            rich.start(1);
            rich.runRound(0, 1, 2, 3, 4, 5);
            rich.world.closeSeason(new FixedDiceRoller());
            rich.toStep(3);
            rich.world.adjustBalance(rich.o(0), 9_000_000);
            rich.world.retireDriver(rich.d(0));
            engine(1).arrange(rich.world);   // everyone gets an offer, and the driver can pay for the first
            Owner driver = rich.world.owners().formerDriver(rich.d(0)).get();
            assertTrue(rich.world.owners().isOwner(driver.getId()));
            assertEquals(9_000_000 - rich.world.owners().ownershipsOf(driver.getId()).get(0).price(), driver.getFortune());
        }
        @Test void profitIsShared(){
            TestWorld w = afterASeason(rules(0, 0, 0, 0, 0.2, 0), 0, 50);
            long profit = w.world.financesFor(w.o(0), TestWorld.YEAR).get().net();
            engine(1).arrange(w.world);
            assertEquals(Math.round(profit * 0.2), w.world.owners().owner(0).getFortune());
        }
        @Test void decadesOfThem() throws Exception {
            TestWorld w = new TestWorld();
            w.signFullGrid();
            engine(1).fillGaps(w.world);
            w.start(1);
            new SeasonRunner(new RandomDiceRoller(new Random(1))).finishSeason(w.world);
            OffseasonRunner runner = new OffseasonRunner(new RandomDiceRoller(new Random(5)), TestWorld.NAMES);
            for(int year = 0; year < 40; year++){
                for(OffseasonRunner.Pause p = runner.advance(w.world); p != OffseasonRunner.Pause.SEASON_STARTED; )
                    p = switch(p){
                        case ADDITIONS -> runner.finishAdditions(w.world);
                        case NEW_TEAMS -> {
                            for(PlannedTeam t : List.copyOf(w.world.pendingNewTeams()))
                                runner.nameTeam(w.world, t, io.rollingstart.engine.TeamGenerator.TeamDetails.withNewOrganization("New " + w.world.teams().size(), Nationality.USA, "New org " + w.world.teams().size()));
                            yield runner.advance(w.world);
                        }
                        default -> runner.confirmCalendars(w.world, OffseasonRunner.suggestedCalendars(w.world));
                    };
                int now = w.world.currentSeason().get().getYear();
                for(Organization o : w.world.organizations()){
                    assertEquals(o.isActive(), w.world.owners().currentOf(o.getId()).isPresent());
                    if(o.isActive())
                        assertTrue(w.world.owners().owner(w.world.owners().currentOf(o.getId()).get().ownerId()).ageIn(now) < 85);
                }
                new SeasonRunner(new RandomDiceRoller(new Random(year))).finishSeason(w.world);
            }
            assertTrue(w.world.owners().ownerships().stream().anyMatch(o -> o.ended() == Ownership.End.RETIRED));
            Path file = dir.resolve("owners.rollingstart");
            new JsonWorldStore().save(w.world, file);
            assertEquals(new Gson().toJson(w.world.toSave()), new Gson().toJson(new JsonWorldStore().load(file).toSave()));
        }
        @TempDir Path dir;
    }

    @Nested class Names {
        @Test void familyNames(){
            assertEquals("Verstappen", TestWorld.NAMES.surnameOf("Max Verstappen", Nationality.NLD));
            assertEquals("van der Zzyzx", TestWorld.NAMES.surnameOf("Jan Piet van der Zzyzx", Nationality.NLD));
            assertEquals("Earnhardt", TestWorld.NAMES.surnameOf("Dale Earnhardt Jr.", Nationality.USA));
            assertEquals("Solo", TestWorld.NAMES.surnameOf("Solo", Nationality.USA));
        }
        @Test void organizationsNamedAfterAFamily(){
            assertEquals("Smith", TestWorld.NAMES.familyIn("Smith Motorsport", Nationality.GBR).get());
            assertEquals("Smith", TestWorld.NAMES.familyIn("John Smith Racing", Nationality.GBR).get());
            assertTrue(TestWorld.NAMES.familyIn("Zzyzx Racing", Nationality.GBR).isEmpty());
        }
        @Test void aRelativeHasAnotherFirstName(){
            for(int i = 0; i < 50; i++){
                String name = TestWorld.NAMES.relative("Smith", Nationality.GBR, false, "John Smith", new RandomDiceRoller(new Random(i)));
                assertTrue(name.endsWith(" Smith"));
                assertNotEquals("John Smith", name);
            }
        }
    }
}
