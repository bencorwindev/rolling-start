package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.AcademyEngine;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.SeasonRunner;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class AcademyTest {
    private static Rules withAcademy(AcademyRules academy){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(), d.market(), d.economy(), academy, d.midSeason(), d.carNumbers(), d.hallOfFame());
    }
    private static Rules neutralOffers(int offers){
        AcademyRules a = AcademyRules.defaults();
        return withAcademy(new AcademyRules(List.of(3, 3, 2, offers, 1, 1, 0, 0), a.sizeMultiple(), a.oversizeFactor(), a.potentialWeight(), a.ownDriverBonus(), a.loyaltyBonus()));
    }

    // Basic world plus the junior series (drivers 6-11, born 2004, so 23 next season), one season played
    private static TestWorld closed(Rules rules, long seed){
        TestWorld w = new TestWorld(rules);
        w.addJunior();
        w.signFullGrid();
        w.signJuniorGrid();
        w.start(1);
        new SeasonRunner(new RandomDiceRoller(new Random(seed))).finishSeason(w.world);
        return w;
    }

    private static List<AcademyContract> joinedIn(World world, int season){
        return world.academyContracts().stream().filter(a -> a.getJoinedSeason() == season).toList();
    }

    @Nested class Recruitment {
        @Test void youngDriversJoinUpToEachStylesPlaces(){
            TestWorld w = closed(Rules.defaults(), 1);
            w.toStep(9);
            List<AcademyContract> joined = new AcademyEngine(new RandomDiceRoller(new Random(1))).recruit(w.world);
            assertEquals(9, joined.size());   // three Neutral organizations, three places each (1.1), at least nine eligible drivers
            for(Organization org : w.orgs)
                assertEquals(3, w.world.academyMembers(org.getId(), YEAR + 1).size());
            for(AcademyContract place : joined)
                assertTrue(w.world.driver(place.getDriverId()).ageAtThisTime(YEAR + 1) <= 23);
        }
        @Test void noPlacesNoRecruits(){
            TestWorld w = closed(neutralOffers(0), 2);
            w.toStep(9);
            assertEquals(List.of(), new AcademyEngine(new RandomDiceRoller(new Random(2))).recruit(w.world));
        }
        // Everyone wants the prospect; they pick a tier-1 organization, and the junior-only organization moves on
        @Test void driversHoldTheirBestOffer(){
            TestWorld w = new TestWorld(neutralOffers(1));
            Series junior = w.addJunior();
            Organization small = w.world.addOrganization("Small", ManagementStyle.NEUTRAL, 10_000_000);
            w.world.addStartingTeam("Junior 3", junior.getId(), small.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            Driver prospect = w.world.addDriver("Prospect", 2009, Nationality.GBR, Gender.FEMALE, 2.0, TestWorld.NEUTRAL, true);
            w.signFullGrid();
            w.signJuniorGrid();
            w.start(1);
            new SeasonRunner(new RandomDiceRoller(new Random(3))).finishSeason(w.world);
            w.toStep(9);
            new AcademyEngine(new RandomDiceRoller(new Random(3))).recruit(w.world);
            long chosen = w.world.academyOf(prospect.getId(), YEAR + 1).get().getOrganizationId();
            assertTrue(chosen != small.getId());
            for(Organization org : w.world.organizations())   // Small has only a junior team, so it runs no academy
                assertEquals(org.getId() == small.getId() ? 0 : 1, w.world.academyMembers(org.getId(), YEAR + 1).size(), org.getName());
        }
        @Test void onlyInStepNine(){
            TestWorld w = closed(Rules.defaults(), 4);
            assertThrows(IllegalStateException.class, () -> new AcademyEngine(new RandomDiceRoller()).recruit(w.world));
        }
        @Test void theRunnerRecruits(){
            TestWorld w = closed(Rules.defaults(), 5);
            OffseasonRunner runner = new OffseasonRunner(new RandomDiceRoller(new Random(5)), TestWorld.NAMES);
            runner.advance(w.world);
            if(runner.finishAdditions(w.world) == OffseasonRunner.Pause.NEW_TEAMS){
                for(PlannedTeam planned : w.world.pendingNewTeams())
                    runner.nameTeam(w.world, planned, io.rollingstart.engine.TeamGenerator.TeamDetails.existing("New " + planned.seriesId(), Nationality.GBR, w.o(0)));
                runner.advance(w.world);
            }
            runner.confirmCalendars(w.world, OffseasonRunner.suggestedCalendars(w.world));
            assertFalse(joinedIn(w.world, YEAR + 1).isEmpty());
        }
    }

    @Nested class Valuations {
        private final FixedDiceRoller middle = new FixedDiceRoller().fractions(0.5, 0.5, 0.5, 0.5);   // no random effect

        @Test void tierOneAcademiesAppealMore(){
            TestWorld w = new TestWorld(neutralOffers(3));
            Series junior = w.addJunior();
            Organization small = w.world.addOrganization("Small", ManagementStyle.NEUTRAL, 10_000_000);
            w.world.addStartingTeam("Junior 3", junior.getId(), small.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            AcademyEngine engine = new AcademyEngine(middle);
            Driver kid = w.drivers.get(6);
            assertEquals(1.0, engine.appeal(w.world, w.orgs.get(0), kid, YEAR), 1e-9);
            assertEquals(0.6, engine.appeal(w.world, small, kid, YEAR), 1e-9);
        }
        @Test void oversizedAcademiesAppealLess(){
            AcademyRules a = AcademyRules.defaults();
            TestWorld w = new TestWorld(withAcademy(new AcademyRules(a.offersByStyle(), 0, 0.75, a.potentialWeight(), a.ownDriverBonus(), a.loyaltyBonus())));
            Driver member = w.world.addDriver("Member", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            Driver kid = w.world.addDriver("Kid", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            w.world.addAcademyContract(member.getId(), w.o(0));
            AcademyEngine engine = new AcademyEngine(middle);
            assertEquals(0.75, engine.appeal(w.world, w.orgs.get(0), kid, YEAR), 1e-9);
            assertEquals(1.0, engine.appeal(w.world, w.orgs.get(1), kid, YEAR), 1e-9);
        }
        // 2.0: home, the academy's record and room for them
        @Test void prestigeIsntEverything(){
            TestWorld w = new TestWorld();
            Driver home = w.world.addDriver("Home", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            Driver away = w.world.addDriver("Away", 2008, Nationality.ITA, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            AcademyEngine engine = new AcademyEngine(middle);
            assertEquals(1.2 + 0.3, engine.appeal(w.world, w.orgs.get(0), away, YEAR), 1e-9);          // two seats, nobody to share them with
            assertEquals(1.2 + 0.3 + 0.15, engine.appeal(w.world, w.orgs.get(0), home, YEAR), 1e-9);
            w.world.addAcademyContract(home.getId(), w.o(0));
            assertEquals(1.2 + 0.3 * 2 / 3, engine.appeal(w.world, w.orgs.get(0), away, YEAR), 1e-9);
        }
        @Test void firstChoicesFeelWanted(){
            AcademyRules rules = AcademyRules.defaults();
            assertEquals(0.5, rules.pickBonus(0), 1e-9);
            assertEquals(0.1, rules.pickBonus(4), 1e-9);
            assertEquals(0, rules.pickBonus(5), 1e-9);
        }
        @Test void driversFavourTheirOwnTeamsOrganization(){
            TestWorld w = new TestWorld(neutralOffers(3));
            Driver kid = w.world.addDriver("Kid", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            w.signRace(kid.getId(), w.t(1), 1);
            AcademyEngine engine = new AcademyEngine(middle);
            assertEquals(1.3, engine.appeal(w.world, w.orgs.get(1), kid, YEAR), 1e-9);
            assertEquals(1.0, engine.appeal(w.world, w.orgs.get(0), kid, YEAR), 1e-9);
        }
        @Test void organizationsValueRatingPotentialAndTheirOwnDrivers(){
            TestWorld w = new TestWorld();
            Driver kid = w.world.addDriver("Kid", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            w.signRace(kid.getId(), w.t(1), 1);
            double potential = w.world.getRules().progression().potential(kid.ageAtThisTime(YEAR), false);
            AcademyEngine engine = new AcademyEngine(middle);
            assertEquals(1.0 + 0.5 * potential, engine.value(w.world, w.orgs.get(0), kid, YEAR), 1e-9);
            assertEquals(1.0 + 0.5 * potential + 0.15, engine.value(w.world, w.orgs.get(1), kid, YEAR), 1e-9);
        }
    }

    @Nested class WorldRules {
        @Test void eachStyleRecruitsItsPlaces(){
            TestWorld w = closed(Rules.defaults(), 6);
            w.toStep(9);
            w.world.addAcademyContract(w.d(6), w.o(0));
            w.world.addAcademyContract(w.d(7), w.o(0));
            w.world.addAcademyContract(w.d(8), w.o(0));
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addAcademyContract(w.d(9), w.o(0)));
            assertEquals("A Neutral organization recruits 3 academy driver(s) a season", e.getMessage());
        }
        // Kid spends two seasons in Org 0's academy without a seat and leaves; Org 0 can't take them back, Org 1 can
        @Test void neverTheSameAcademyTwice(){
            TestWorld w = new TestWorld();
            Driver kid = w.world.addDriver("Kid", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            AcademyContract first = w.world.addAcademyContract(kid.getId(), w.o(0));
            for(int season = 0; season < 2; season++){
                w.signFullGrid();
                w.start(1);
                w.runRound();
                w.world.closeSeason(new RandomDiceRoller(new Random(7)));
            }
            w.toStep(6);
            w.world.exitAcademy(first.getId(), AcademyExitReason.NO_SEAT);
            w.toStep(9);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAcademyContract(kid.getId(), w.o(0)));
            assertEquals("Driver " + kid.getId() + " has already been in organization " + w.o(0) + "'s academy", e.getMessage());
            assertEquals(w.o(1), w.world.addAcademyContract(kid.getId(), w.o(1)).getOrganizationId());
        }
        @Test void tierOneDriversDontJoin(){
            TestWorld w = new TestWorld();
            Driver kid = w.world.addDriver("Kid", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            w.signRace(kid.getId(), w.t(0), 1);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAcademyContract(kid.getId(), w.o(1)));
            assertEquals("Drivers with a tier-1 race seat don't join academies", e.getMessage());
        }
    }
}
