package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.AcademyEngine;
import io.rollingstart.engine.MarketEngine;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.3 career pathways. The basic world plus Junior (tier 2 under Formula, prestige 1.0) and a
// second pyramid, Sports (prestige 0.7), with one series at tier 1 and one team (Sports 0, of
// organization 2). Seat scores: Formula 1.0, Sports 0.7, Junior 0.6.
public class PathwaysTest {
    private static final class Pathways {
        final TestWorld w = new TestWorld();
        final Series junior = w.addJunior();
        final Series sports;
        final Team sportsTeam;
        Pathways(){
            Pyramid p = w.world.addPyramid("Sportscars", 0.7);
            sports = w.world.addSeries("Sports", p.getID(), 1, 2, 3, 5, w.simple.getId(), TestWorld.TEST_LENGTH);
            sportsTeam = w.world.addStartingTeam("Sports 0", sports.getId(), w.o(2), Nationality.USA, 1.5, TestWorld.NEUTRAL);
        }
        SeatContract sign(long driverId, long teamId){
            return w.world.addSeatContract(driverId, teamId, ContractType.RACE, YEAR, TestWorld.salaries(1, w.world.minimumSalary(teamId)), false, false, Optional.empty());
        }
    }

    @Nested class StepsUp {
        @Test void aHigherTierOrAMoreValuableSeat(){
            Pathways p = new Pathways();
            long f = p.w.formula.getId(), j = p.junior.getId(), s = p.sports.getId();
            assertTrue(p.w.world.isStepUp(j, f));
            assertFalse(p.w.world.isStepUp(f, j));
            assertTrue(p.w.world.isStepUp(j, s));    // 0.6 to 0.7
            assertFalse(p.w.world.isStepUp(s, j));
            assertTrue(p.w.world.isStepUp(s, f));
            assertFalse(p.w.world.isStepUp(f, s));
            assertFalse(p.w.world.isStepUp(f, f));   // same series: wait for the contract to end
            assertEquals(0.6, p.w.world.seatScore(p.junior), 1e-9);
        }
    }

    @Nested class JuniorSeries {
        @Test void aTierOneDriverDoesntDropIntoAnyJuniorSeries(){
            Pathways p = new Pathways();
            long pro = p.w.d(0);
            p.sign(pro, p.sportsTeam.getId());
            assertFalse(p.w.world.mayRaceIn(pro, p.junior.getId()));   // another pyramid's tier 2
            assertTrue(p.w.world.mayRaceIn(pro, p.w.formula.getId()));
            assertTrue(p.w.world.mayRaceIn(p.w.d(1), p.junior.getId()));   // never held a seat
        }
    }

    @Nested class Ladders {
        @Test void theNextStepIsOneTierUpTheirOwnPyramid(){
            Pathways p = new Pathways();
            long junior = p.w.d(6);
            p.sign(junior, p.w.t(3));
            assertEquals(p.junior, p.w.world.careerSeries(junior).get());
            assertTrue(MarketEngine.isPathwaySeat(p.w.world, junior, p.w.world.team(p.w.t(0))));
            assertFalse(MarketEngine.isPathwaySeat(p.w.world, junior, p.sportsTeam));
            assertFalse(MarketEngine.isPathwaySeat(p.w.world, p.w.d(7), p.w.world.team(p.w.t(0))));   // no seat yet, no academy
        }
        @Test void teamsScoutTheirOwnPyramid(){
            Pathways p = new Pathways();
            long junior = p.w.d(6);
            p.sign(junior, p.w.t(3));
            assertTrue(MarketEngine.fromOwnLadder(p.w.world, junior, p.w.world.team(p.w.t(0))));
            assertFalse(MarketEngine.fromOwnLadder(p.w.world, junior, p.sportsTeam));
            assertFalse(MarketEngine.fromOwnLadder(p.w.world, junior, p.w.world.team(p.w.t(4))));   // the same tier isn't lower
        }
        @Test void academiesRecruitInTheirOwnPyramids(){
            Pathways p = new Pathways();
            p.sign(p.w.d(0), p.sportsTeam.getId());
            p.sign(p.w.d(6), p.w.t(3));
            Organization formulaOnly = p.w.world.organization(p.w.o(0));
            assertFalse(AcademyEngine.inReach(p.w.world, formulaOnly, p.w.world.driver(p.w.d(0)), YEAR));   // racing in Sports
            assertTrue(AcademyEngine.inReach(p.w.world, formulaOnly, p.w.world.driver(p.w.d(6)), YEAR));
            assertTrue(AcademyEngine.inReach(p.w.world, formulaOnly, p.w.world.driver(p.w.d(1)), YEAR));    // a free agent
            assertTrue(AcademyEngine.inReach(p.w.world, p.w.world.organization(p.w.o(2)), p.w.world.driver(p.w.d(0)), YEAR));   // it owns Sports 0
        }
    }

    @Nested class DevelopmentTiers {
        // The youth bonus with development tiers from tier 2, so Junior counts; the same dice for
        // both worlds give the same random factor
        private static double value(double youthBonus, long driverOffset){
            Rules d = Rules.defaults();
            MarketRules m = d.market();
            MarketRules market = new MarketRules(m.teamValuationMin(), m.teamValuationMax(), m.driverValuationMin(), m.driverValuationMax(), m.carFitBonus(),
                m.potentialWeight(), m.academyBonus(), m.barredChampionBonus(), m.tierScoreStep(), m.teamStrengthWeight(), m.academyLoyalty(), m.homeBonus(),
                m.salaryWeight(), m.reservePotentialWeight(), m.reserveAskShare(), m.organizationBonus(), m.organizationLoyalty(), m.enduranceSeatChance(),
                m.pathwayBonus(), m.pyramidScoutBonus(), m.reservePyramidBonus(), 2, 19, youthBonus);
            Rules rules = new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(),
                d.career(), market, d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame());
            TestWorld w = new TestWorld(rules);
            w.addJunior();
            Driver teen = w.world.addDriver("Teen", YEAR + 1 - 16, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            long driver = driverOffset < 0 ? teen.getId() : w.d((int) driverOffset);
            return new MarketEngine(new RandomDiceRoller(new Random(4))).teamValue(w.world, w.world.team(w.t(3)), driver);
        }
        @Test void theLowestTiersFavourDriversUnderNineteen(){
            assertTrue(value(0.5, -1) > value(0, -1) + 0.4);         // 16: 0.5 times a random factor of 0.85-1.15
            assertEquals(value(0, 6), value(0.5, 6), 1e-9);          // 22: no bonus
        }
        @Test void theDefaultsStartAtTierThree(){
            assertEquals(3, Rules.defaults().market().youthTierFrom());
            assertEquals(19, Rules.defaults().market().youthAgeLimit());
            assertEquals(0.5, Rules.defaults().market().youthBonus());
        }
    }
}
