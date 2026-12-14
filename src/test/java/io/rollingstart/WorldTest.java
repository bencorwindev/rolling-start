package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class WorldTest {
    private static Rules rulesWithCareer(CareerRules career){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), career, d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame());
    }

    // A world one season in: one race finished in the given order, season closed
    // (seeded dice settle any ties, such as empty teams level on zero points)
    private static TestWorld afterOneSeason(TestWorld w, long... order){
        w.start(1);
        w.runRound(order);
        w.world.closeSeason(new RandomDiceRoller(new java.util.Random(1)));
        return w;
    }

    @Nested class IdsAndLookups {
        @Test void idsCountUpFromZeroPerKind(){
            TestWorld w = new TestWorld();
            assertEquals(0, w.pyramid.getID());
            assertEquals(1, w.bonus.getId());
            assertEquals(1, w.oval.getId());
            assertEquals(2, w.t(2));
            assertEquals(5, w.d(5));
        }
        @Test void driversKeepTheirGender(){
            TestWorld w = new TestWorld();
            Driver driver = w.world.addDriver("Ana", 2005, Nationality.ESP, Gender.FEMALE, 1.0, TestWorld.NEUTRAL, false);
            assertEquals(Gender.FEMALE, driver.getGender());
            assertEquals("she", driver.getGender().getPronoun());
            assertThrows(IllegalArgumentException.class, () -> w.world.addDriver("Nobody", 2005, Nationality.ESP, null, 1.0, TestWorld.NEUTRAL, false));
        }
        @Test void unknownIdThrows(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.driver(42));
            assertEquals("No driver with ID 42", e.getMessage());
        }
        @Test void collectionsAreReadOnly(){
            TestWorld w = new TestWorld();
            assertThrows(UnsupportedOperationException.class, () -> w.world.drivers().clear());
        }
        @Test void seriesInOrdersByTier(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            assertEquals(List.of(w.formula, junior), w.world.seriesIn(w.pyramid.getID()));
        }
        @Test void teamQueries(){
            TestWorld w = new TestWorld();
            assertEquals(3, w.world.activeTeamsIn(w.formula.getId()).size());
            assertEquals(List.of(w.teams.get(1)), w.world.teamsOf(w.o(1)));
        }
    }

    @Nested class Phases {
        @Test void setupThenSeasonThenOffseason(){
            TestWorld w = new TestWorld();
            assertEquals(World.Phase.SETUP, w.world.phase());
            assertEquals(YEAR, w.world.upcomingYear());
            w.signFullGrid();
            w.start(1);
            assertEquals(World.Phase.IN_SEASON, w.world.phase());
            assertEquals(0, w.world.completedRounds());
            w.runRound();
            assertEquals(1, w.world.completedRounds());
            w.world.closeSeason(new FixedDiceRoller());
            assertEquals(World.Phase.OFFSEASON, w.world.phase());
            assertEquals(YEAR + 1, w.world.upcomingYear());
            assertEquals(YEAR, w.world.season(YEAR).getYear());
        }
        @Test void structureCannotChangeDuringSeason(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addPyramid("Late", 0.5));
            assertEquals("Adding a pyramid is only possible between seasons", e.getMessage());
            assertThrows(IllegalStateException.class, () -> w.world.addDriver("Late", 2000, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            assertThrows(IllegalStateException.class, () -> w.world.changeScoringSystem(w.formula.getId(), w.bonus.getId()));
            assertThrows(IllegalStateException.class, () -> w.world.upcomingYear());
        }
        @Test void roundActionsNeedASeason(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> w.world.setLineups(Map.of()));
            assertThrows(IllegalStateException.class, () -> w.world.closeSeason(new FixedDiceRoller()));
        }
        @Test void offseasonActionsNeedAnOffseason(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> w.world.changeDriverRating(w.d(0), 2.0));
            assertThrows(IllegalStateException.class, () -> w.world.retireDriver(w.d(0)));
            assertThrows(IllegalStateException.class, () -> w.world.foldTeam(w.t(0)));
        }
        @Test void afterTheLastRoundOnlyClosingRemains(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(1);
            w.runRound();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.setLineups(Map.of()));
            assertEquals("Every round of 2026 has run; close the season first", e.getMessage());
        }
    }

    @Nested class Structure {
        @Test void firstPyramidMustBeTopPrestige(){
            World world = new World(Rules.defaults(), YEAR);
            Exception e = assertThrows(IllegalArgumentException.class, () -> world.addPyramid("Small", 0.5));
            assertEquals("The first pyramid must have prestige 1.0", e.getMessage());
        }
        @Test void onlyOnePyramidAtTopPrestige(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addPyramid("Rival", 1.0));
            assertEquals("Only the first pyramid has prestige 1.0", e.getMessage());
            assertDoesNotThrow(() -> w.world.addPyramid("Rival", 0.8));
        }
        @Test void oneTierOneSeriesPerPyramid(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addSeries("Second", w.pyramid.getID(), 1, 2, 3, 5, 0, RaceLength.laps(10)));
            assertEquals("Pyramid 0 already has a tier-1 series", e.getMessage());
        }
        @Test void noTierGaps(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addSeries("Deep", w.pyramid.getID(), 3, 2, 3, 5, 0, RaceLength.laps(10)));
            assertEquals("A tier-3 series needs a tier-2 series in the same pyramid", e.getMessage());
        }
        @Test void severalSeriesMayShareALowerTier(){
            TestWorld w = new TestWorld();
            w.world.addSeries("F4 North", w.pyramid.getID(), 2, 1, 3, 5, 0, RaceLength.laps(10));
            assertDoesNotThrow(() -> w.world.addSeries("F4 South", w.pyramid.getID(), 2, 1, 3, 5, 0, RaceLength.laps(10)));
        }
        @Test void minimumTeamsFloorFromRules(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addSeries("Tiny", w.pyramid.getID(), 2, 2, 2, 5, 0, RaceLength.laps(10)));
            assertEquals("Minimum teams must be at least 3", e.getMessage());
        }
        @Test void seriesNeedsRealReferences(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalArgumentException.class, () -> w.world.addSeries("Lost", 9, 1, 2, 3, 5, 0, RaceLength.laps(10)));
            assertThrows(IllegalArgumentException.class, () -> w.world.addSeries("Lost", w.pyramid.getID(), 2, 2, 3, 5, 9, RaceLength.laps(10)));
            assertThrows(IllegalArgumentException.class, () -> w.world.changeScoringSystem(w.formula.getId(), 9));
        }
        @Test void changeScoringSystemBetweenSeasons(){
            TestWorld w = new TestWorld();
            w.world.changeScoringSystem(w.formula.getId(), w.bonus.getId());
            assertEquals(w.bonus.getId(), w.formula.getScoringSystemId());
        }
    }

    @Nested class Teams {
        @Test void startingTeamsOnlyInSetup(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addStartingTeam("Late", w.formula.getId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL));
            assertEquals("Adding a starting team is only possible before the first season", e.getMessage());
        }
        @Test void startingTeamsStopAtMaximum(){
            TestWorld w = new TestWorld();
            w.world.addStartingTeam("Four", w.formula.getId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            w.world.addStartingTeam("Five", w.formula.getId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addStartingTeam("Six", w.formula.getId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL));
            assertEquals("Formula already has its maximum of 5 teams", e.getMessage());
        }
        @Test void organizationMayOwnTwoTeamsInOneSeries(){
            TestWorld w = new TestWorld();
            assertDoesNotThrow(() -> w.world.addStartingTeam("B Team", w.formula.getId(), w.o(0), Nationality.GBR, 1.2, TestWorld.NEUTRAL));
        }
        @Test void newTeamFieldsComeFromTheWorld(){
            TestWorld w = new TestWorld();
            Team team = w.teams.get(0);
            assertEquals(TeamStatus.ACTIVE, team.getStatus());
            assertEquals(YEAR, team.getFirstSeason());
        }
        @Test void requiredTeamOnlyFromThePlan(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.toStep(4);
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addRequiredTeam("Extra", w.formula.getId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL));
            assertEquals("New teams must be planned first", e.getMessage());
            w.fold(w.t(2));
            assertEquals(List.of(new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.REQUIRED)), w.plan());
            Team added = w.world.addRequiredTeam("Replacement", w.formula.getId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            assertEquals(YEAR + 1, added.getFirstSeason());
            assertEquals(List.of(), w.world.pendingNewTeams());
            e = assertThrows(IllegalStateException.class, () -> w.world.addRequiredTeam("Extra", w.formula.getId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL));
            assertEquals("No required team is planned for Formula", e.getMessage());
        }
        @Test void expansionOnlyFromASuccessfulRoll(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            assertEquals(List.of(), w.plan());
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addExpansionTeam("Hopeful", w.formula.getId(), w.o(0), Nationality.GBR, 1.5, TestWorld.NEUTRAL));
            assertEquals("No expansion team is planned for Formula", e.getMessage());

            TestWorld lucky = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            assertEquals(List.of(new PlannedTeam(lucky.formula.getId(), PlannedTeam.Kind.EXPANSION), new PlannedTeam(lucky.formula.getId(), PlannedTeam.Kind.EXPANSION)), lucky.planExpansion());
            lucky.world.addExpansionTeam("Expansion", lucky.formula.getId(), lucky.o(1), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            lucky.world.addExpansionTeam("Expansion 2", lucky.formula.getId(), lucky.o(1), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            e = assertThrows(IllegalStateException.class, () -> lucky.world.addExpansionTeam("Again", lucky.formula.getId(), lucky.o(1), Nationality.GBR, 1.5, TestWorld.NEUTRAL));
            assertEquals("No expansion team is planned for Formula", e.getMessage());
        }
        // 1.2: once a driver has raced at a tier, they can't sign lower in the same pyramid
        @Test void noDroppingDownAPyramid(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            w.signFullGrid();
            w.signJuniorGrid();
            w.start(1);
            w.runRound();
            w.world.closeSeason(new FixedDiceRoller());
            assertFalse(w.world.mayRaceIn(w.d(0), junior.getId()));
            assertTrue(w.world.mayRaceIn(w.d(6), w.formula.getId()));   // moving up is fine
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(0), w.t(3), 1));
            assertEquals("Driver 0 has raced in Formula, so can't drop down to Junior", e.getMessage());
        }
        @Test void otherPyramidsStayOpen(){
            TestWorld w = new TestWorld();
            Series cup = w.world.addSeries("Cup", w.world.addPyramid("Stock", 0.5).getID(), 1, 2, 3, 4, w.simple.getId(), TestWorld.TEST_LENGTH);
            assertTrue(w.world.mayRaceIn(w.d(0), cup.getId()));
            w.signRace(w.d(0), w.t(0), 1);
            assertTrue(w.world.mayRaceIn(w.d(0), cup.getId()));
        }
        @Test void belowMinimumMeansRequiredTeamsNotExpansion(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.fold(w.t(2));
            assertEquals(List.of(new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.REQUIRED)), w.planExpansion());
        }
        @Test void expansionsResetEachOffseason(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.planExpansion();
            w.world.addExpansionTeam("Fourth", w.formula.getId(), w.o(1), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            w.world.addExpansionTeam("Fifth", w.formula.getId(), w.o(1), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            w.signFullGrid();
            w.start(1);
            w.runRound(0, 1, 2, 3, 4, 5);
            w.world.closeSeason(new FixedDiceRoller());
            w.toStep(4);
            w.world.changeTeamLimits(w.formula.getId(), 3, 7);   // room again
            w.planExpansion();
            assertDoesNotThrow(() -> w.world.addExpansionTeam("Sixth", w.formula.getId(), w.o(1), Nationality.GBR, 1.5, TestWorld.NEUTRAL));
        }
        @Test void planOncePerOffseason(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.plan();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.planNewTeams(TestWorld.ALWAYS_EXPAND));
            assertEquals("New teams have already been planned this offseason", e.getMessage());
        }
        @Test void stepFourNeedsThePlanAndEveryPlannedTeam(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.toStep(4);
            Exception e = assertThrows(IllegalStateException.class, w.world::advanceOffseason);
            assertEquals("New teams must be planned before the offseason moves on", e.getMessage());
            w.world.planNewTeams(TestWorld.ALWAYS_EXPAND);
            e = assertThrows(IllegalStateException.class, w.world::advanceOffseason);
            assertEquals("2 planned team(s) must be founded first", e.getMessage());
            w.world.addExpansionTeam("New", w.formula.getId(), w.o(1), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            w.world.addExpansionTeam("Newer", w.formula.getId(), w.o(1), Nationality.GBR, 1.5, TestWorld.NEUTRAL);
            assertEquals(5, w.world.advanceOffseason());
            assertFalse(w.world.newTeamsPlanned());
        }
        @Test void additionsComeBeforeThePlan(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.toStep(4);
            Series added = w.world.addSeries("Sprint Cup", w.world.addPyramid("Sprint", 0.5).getID(), 1, 1, 3, 4, 0, RaceLength.laps(10));
            assertEquals(3, w.plan().stream().filter(p -> p.seriesId() == added.getId() && p.kind() == PlannedTeam.Kind.REQUIRED).count());
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.addPyramid("Late", 0.4));
            assertEquals("Adding a pyramid happens before new teams are planned this offseason", e.getMessage());
            assertDoesNotThrow(() -> w.world.addTrack("Late Ring", Nationality.GBR, TrackType.ROAD, 3000));
        }
        @Test void foldsComeBeforeNewTeams(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.underThreshold(w.o(0));
            w.plan();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.foldTeam(w.t(0)));
            assertEquals("Teams must fold before new teams are planned this offseason", e.getMessage());
        }
        @Test void inactiveOrganizationCannotFoundTeams(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.fold(w.t(2));
            w.plan();
            assertThrows(IllegalStateException.class, () -> w.world.addRequiredTeam("Revival", w.formula.getId(), w.o(2), Nationality.GBR, 1.5, TestWorld.NEUTRAL));
        }
    }

    private static TestWorld fullGrid(TestWorld w){
        w.signFullGrid();
        return w;
    }

    @Nested class StartingSeasons {
        @Test void everySeriesNeedsACalendar(){
            TestWorld w = new TestWorld();
            w.addJunior();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.startSeason(Map.of(w.formula.getId(), List.of(w.road.getId()))));
            assertEquals("Every series needs a calendar, and only existing series can have one", e.getMessage());
            assertEquals(World.Phase.SETUP, w.world.phase());
        }
        @Test void calendarTracksMustExist(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalArgumentException.class, () -> w.world.startSeason(Map.of(w.formula.getId(), List.of(9L))));
        }
        @Test void seriesNeedsEnoughTeams(){
            TestWorld w = new TestWorld();
            Series junior = w.world.addSeries("Junior", w.pyramid.getID(), 2, 2, 3, 5, 0, RaceLength.laps(10));
            Exception e = assertThrows(IllegalStateException.class, () -> w.start(1));
            assertEquals(junior.getName() + " has 0 active teams; it needs 3 to 5", e.getMessage());
        }
        @Test void ratingsAreSnapshotted(){
            TestWorld w = new TestWorld();
            Season season = w.start(1);
            assertEquals(1.5, season.startingDriverRating(w.d(0)).getAsDouble());
            assertEquals(1.4, season.startingTeamRating(w.t(1)).get().rating());
        }
        @Test void cannotStartTwice(){
            TestWorld w = new TestWorld();
            w.start(1);
            assertThrows(IllegalStateException.class, () -> w.start(1));
        }
    }

    @Nested class SeatContracts {
        @Test void signingInSetupStartsRoundOneOfFirstSeason(){
            TestWorld w = new TestWorld();
            SeatContract contract = w.signRace(w.d(0), w.t(0), 2);
            assertEquals(YEAR, contract.getStartSeason());
            assertEquals(1, contract.getStartRound());
            assertEquals(DriverStatus.ACTIVE, w.drivers.get(0).getStatus());
        }
        @Test void lengthFromRules(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(0), w.t(0), 5));
            assertEquals("A race contract must last 1 to 4 seasons", e.getMessage());
            e = assertThrows(IllegalArgumentException.class, () -> w.world.addSeatContract(w.d(0), w.t(0), ContractType.RESERVE, YEAR + 1,
                TestWorld.salaries(2, TestWorld.MIN_RESERVE_SALARY), false, false, Optional.empty()));
            assertEquals("A reserve contract must last 1 season", e.getMessage());
        }
        @Test void minimumSalaryForTheTier(){
            TestWorld w = new TestWorld();
            assertEquals(TestWorld.MIN_SALARY, w.world.minimumSalary(w.t(0)));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addSeatContract(w.d(0), w.t(0), ContractType.RACE, YEAR,
                TestWorld.salaries(1, TestWorld.MIN_SALARY - 1), false, false, Optional.empty()));
            assertEquals("Salaries for this seat must be at least $200000", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.addSeatContract(w.d(0), w.t(0), ContractType.RESERVE, YEAR,
                TestWorld.salaries(1, TestWorld.MIN_RESERVE_SALARY - 1), false, false, Optional.empty()));
            assertDoesNotThrow(() -> w.signReserve(w.d(0), w.t(0)));
        }
        @Test void thresholdIsTheSeriesSize(){
            TestWorld w = new TestWorld();
            w.addJunior();
            assertEquals(500_000, w.world.debtThreshold(w.t(0)));
            assertEquals(175_000, w.world.debtThreshold(w.t(3)));
            assertEquals(675_000, w.world.organizationDebtThreshold(w.o(0)));
        }
        @Test void oneRaceContractAtATime(){
            TestWorld w = new TestWorld();
            w.signRace(w.d(0), w.t(0), 2);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(0), w.t(1), 1));
            assertEquals("Driver 0 already has a race contract for that time", e.getMessage());
        }
        @Test void noMoreRaceContractsThanSeats(){
            TestWorld w = new TestWorld();
            w.signRace(w.d(0), w.t(0), 1);
            w.signRace(w.d(1), w.t(0), 1);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(2), w.t(0), 1));
            assertEquals("Team 0 has no free race seat for that time", e.getMessage());
        }
        @Test void onePayDriverPerTeam(){
            TestWorld w = new TestWorld();
            w.world.addSeatContract(w.d(0), w.t(0), ContractType.RACE, YEAR, TestWorld.salaries(1, TestWorld.MIN_SALARY), true, false, Optional.empty());
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addSeatContract(w.d(1), w.t(0), ContractType.RACE, YEAR,
                TestWorld.salaries(1, TestWorld.MIN_SALARY), true, false, Optional.empty()));
            assertEquals("Team 0 already has a pay driver for that time", e.getMessage());
        }
        @Test void reservesOnlyAtTierOne(){
            TestWorld w = new TestWorld();
            w.addJunior();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signReserve(w.d(0), w.t(3)));
            assertEquals("Only tier-1 teams sign reserves", e.getMessage());
        }
        @Test void reserveLimitAndOneReserveRolePerDriver(){
            TestWorld w = new TestWorld();
            w.signReserve(w.d(0), w.t(0));
            w.signReserve(w.d(1), w.t(0));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signReserve(w.d(2), w.t(0)));
            assertEquals("Team 0 already has 2 reserves for that time", e.getMessage());
            e = assertThrows(IllegalArgumentException.class, () -> w.signReserve(w.d(0), w.t(1)));
            assertEquals("Driver 0 already has a reserve contract for that time", e.getMessage());
        }
        @Test void reserveMayRaceForAnotherTeam(){
            TestWorld w = TestWorld.sharedOrganization();
            w.signRace(w.d(2), w.t(1), 1);
            assertDoesNotThrow(() -> w.signReserve(w.d(2), w.t(0)));
        }
        @Test void retiredDriversAndFoldedTeamsCannotSign(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            w.toStep(3);
            w.world.retireDriver(w.d(0));
            w.fold(w.t(2));
            w.plan();
            w.world.addRequiredTeam("Replacement", w.formula.getId(), w.o(0), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(0), w.t(0), 1));
            assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(1), w.t(2), 1));
        }
        @Test void freeSeatAfterAContractEnds(){
            TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
            assertDoesNotThrow(() -> w.signRace(w.d(0), w.t(1), 1));
        }

        @Nested class Subsidies {
            private TestWorld withAcademyDriver(){
                TestWorld w = new TestWorld();
                w.drivers.add(w.world.addDriver("Youngster", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
                w.toStep(9);
                w.world.addAcademyContract(w.d(6), w.o(1));
                return w;
            }
            private SeatContract signSubsidized(TestWorld w, long teamId, long payerId){
                return w.world.addSeatContract(w.d(6), teamId, ContractType.RACE, YEAR, TestWorld.salaries(1, TestWorld.MIN_SALARY), false, false,
                    Optional.of(new SeatContract.Subsidy(payerId, List.of(50_000L))));
            }
            @Test void academyOrganizationSubsidizesOutsideSeat(){
                TestWorld w = withAcademyDriver();
                assertEquals(50_000, signSubsidized(w, w.t(0), w.o(1)).subsidyFor(YEAR));
            }
            @Test void notForItsOwnTeam(){
                TestWorld w = withAcademyDriver();
                Exception e = assertThrows(IllegalArgumentException.class, () -> signSubsidized(w, w.t(1), w.o(1)));
                assertEquals("An organization cannot subsidize a seat at its own team", e.getMessage());
            }
            @Test void onlyTheAcademyOrganization(){
                TestWorld w = withAcademyDriver();
                Exception e = assertThrows(IllegalArgumentException.class, () -> signSubsidized(w, w.t(0), w.o(2)));
                assertEquals("Only the organization whose academy holds the driver can subsidize them", e.getMessage());
            }
            @Test void extraStingyPaysNoSubsidies(){
                TestWorld w = new TestWorld();
                Organization stingy = w.world.addOrganization("Stingy", ManagementStyle.EXTRA_STINGY, 0);
                w.world.addStartingTeam("Stingy Racing", w.formula.getId(), stingy.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);   // so it runs an academy
                w.drivers.add(w.world.addDriver("Youngster", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
                w.toStep(9);
                w.world.addAcademyContract(w.d(6), stingy.getId());
                Exception e = assertThrows(IllegalArgumentException.class, () -> signSubsidized(w, w.t(0), stingy.getId()));
                assertEquals("Extra Stingy organizations pay no subsidies", e.getMessage());
            }
        }

        @Nested class MidSeason {
            @Test void replacementStartsNextRound(){
                TestWorld w = TestWorld.strugglingDriverOne();
                SeatContract old = w.world.raceContractOf(w.d(1), YEAR + 1, 3).get();
                Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(6), w.t(0), 1));
                assertEquals("Team 0 has no free race seat for that time", e.getMessage());
                w.world.terminateContract(old.getId(), ContractEndReason.DROPPED);
                assertEquals(2, old.getTerminatedLastRound());
                SeatContract replacement = w.signRace(w.d(6), w.t(0), 1);
                assertEquals(3, replacement.getStartRound());
                assertEquals(DriverStatus.FREE_AGENT, w.drivers.get(1).getStatus());
                assertEquals(DriverStatus.ACTIVE, w.drivers.get(6).getStatus());
            }
        }

        @Nested class Endings {
            @Test void noDropsInTheOffseason(){
                TestWorld w = new TestWorld();
                SeatContract two = w.signRace(w.d(0), w.t(0), 2);
                for(int i = 1; i < 6; i++)
                    w.signRace(w.d(i), w.t(i / 2), 1);
                afterOneSeason(w, 0, 1, 2, 3, 4, 5);
                w.toStep(6);
                Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.terminateContract(two.getId(), ContractEndReason.DROPPED));
                assertEquals("Dropped contract endings only happen during a season", e.getMessage());
            }
            @Test void expiredContractsCannotEnd(){
                TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
                long id = w.world.raceContractOf(w.d(0), YEAR, 1).get().getId();
                Exception e = assertThrows(IllegalStateException.class, () -> w.world.terminateContract(id, ContractEndReason.DROPPED));
                assertEquals("Contract " + id + " has already expired", e.getMessage());
            }
            @Test void automaticReasonsAreRefused(){
                TestWorld w = new TestWorld();
                SeatContract contract = w.signRace(w.d(0), w.t(0), 1);
                Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.terminateContract(contract.getId(), ContractEndReason.TEAM_FOLDED));
                assertTrue(e.getMessage().endsWith("contract endings happen automatically"), e.getMessage());
                assertThrows(IllegalArgumentException.class, () -> w.world.terminateContract(contract.getId(), ContractEndReason.RETIRED));
            }
            @Test void expiryMakesDriversFreeAgents(){
                TestWorld w = afterOneSeason(fullGrid(new TestWorld()), 0, 1, 2, 3, 4, 5);
                assertEquals(DriverStatus.FREE_AGENT, w.drivers.get(0).getStatus());
            }
        }
    }

    @Nested class ReleaseClausesAndExpectations {
        // Driver 0 (expected 1st) has a two-season contract with a release clause; driver 5 (expected 6th) too
        private TestWorld world(){
            TestWorld w = new TestWorld();
            for(int i = 0; i < 6; i++)
                w.world.addSeatContract(w.d(i), w.t(i / 2), ContractType.RACE, YEAR + 1, TestWorld.salaries(2, TestWorld.MIN_SALARY), false, i == 0 || i == 5, Optional.empty());
            return w;
        }
        @Test void expectedPositionsRankStrength(){
            TestWorld w = world();
            w.start(1);
            assertEquals(Map.of(w.d(0), 1, w.d(1), 2, w.d(2), 3, w.d(3), 4, w.d(4), 5, w.d(5), 6), w.world.expectedPositions(YEAR, w.formula.getId()));
        }
        @Test void equalStrengthSharesExpectedPosition(){
            TestWorld w = new TestWorld(Rules.defaults(), 1.5, 1.4, 1.5, 1.2, 1.1, 1.0);
            w.signFullGrid();
            w.start(1);
            Map<Long, Integer> expected = w.world.expectedPositions(YEAR, w.formula.getId());
            assertEquals(2, expected.get(w.d(1)));
            assertEquals(2, expected.get(w.d(2)));
            assertEquals(4, expected.get(w.d(3)));
        }
        @Test void calendarWeightedSpecialtiesCount(){
            TestWorld w = new TestWorld();
            Driver ovalist = w.world.addDriver("Ovalist", 2000, Nationality.USA, Gender.MALE, 1.2, new TrackAdjustments(0.3, 0), false);
            for(int i = 0; i < 6; i++)
                if(i != 3)
                    w.signRace(w.d(i), w.t(i / 2), 1);
            w.signRace(ovalist.getId(), w.t(1), 1);
            w.numberCars();
            w.world.startSeason(Map.of(w.formula.getId(), List.of(w.oval.getId())));
            Map<Long, Integer> expected = w.world.expectedPositions(YEAR, w.formula.getId());
            assertEquals(2, expected.get(ovalist.getId()));   // 1.2 + 0.3 + 1.4 = 2.9 on ovals, level with driver 1
            assertEquals(2, expected.get(w.d(1)));
            assertEquals(4, expected.get(w.d(2)));
        }
        @Test void underperformanceTriggersReleaseClause(){
            TestWorld w = afterOneSeason(world(), 5, 4, 3, 2, 1, 0);
            assertTrue(w.world.underperformed(w.d(0), YEAR));
            assertFalse(w.world.underperformed(w.d(5), YEAR));
            assertEquals(1, w.world.consecutiveUnderperformances(w.d(0)));
            SeatContract driver0 = w.world.raceContractOf(w.d(0), YEAR + 1, 1).get();
            SeatContract driver5 = w.world.raceContractOf(w.d(5), YEAR + 1, 1).get();
            w.toStep(6);
            w.world.terminateContract(driver0.getId(), ContractEndReason.RELEASE_CLAUSE);
            assertEquals(ContractEndReason.RELEASE_CLAUSE, driver0.getEndReason().get());
            assertEquals(YEAR + 1, driver0.getTerminatedSeason());     // ends before next season begins
            assertEquals(0, driver0.getTerminatedLastRound());
            assertFalse(driver0.isActiveIn(YEAR + 1, 1));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.terminateContract(driver5.getId(), ContractEndReason.RELEASE_CLAUSE));
            assertEquals("A release clause triggers only after finishing 2 or more places below expected", e.getMessage());
        }
        @Test void releaseClauseNeedsTheClause(){
            TestWorld w = afterOneSeason(world(), 5, 4, 3, 2, 1, 0);
            SeatContract driver1 = w.world.raceContractOf(w.d(1), YEAR + 1, 1).get();
            w.toStep(6);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.terminateContract(driver1.getId(), ContractEndReason.RELEASE_CLAUSE));
            assertEquals("Contract " + driver1.getId() + " has no release clause", e.getMessage());
        }
        @Test void releaseClauseOnlyInOffseason(){
            TestWorld w = world();
            w.start(1);
            long id = w.world.raceContractOf(w.d(0), YEAR, 1).get().getId();
            assertThrows(IllegalStateException.class, () -> w.world.terminateContract(id, ContractEndReason.RELEASE_CLAUSE));
        }
    }

    @Nested class Academies {
        private TestWorld withYoungster(){
            TestWorld w = new TestWorld(rulesWithCareer(new CareerRules(1, 4, 1, 2, 23, 26, 2, 1, 3, 1, 23, 10, 0.10)));
            w.drivers.add(w.world.addDriver("Youngster", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.signFullGrid();
            return w;
        }
        @Test void joinAgeFromRules(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAcademyContract(w.d(0), w.o(0)));
            assertEquals("Drivers join an academy at 23 or younger", e.getMessage());
        }
        @Test void oneAcademyAtATime(){
            TestWorld w = withYoungster();
            w.toStep(9);
            w.world.addAcademyContract(w.d(6), w.o(0));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAcademyContract(w.d(6), w.o(1)));
            assertEquals("Driver 6 is already in an academy", e.getMessage());
        }
        @Test void noJoiningDuringSeason(){
            TestWorld w = withYoungster();
            w.start(1);
            assertThrows(IllegalStateException.class, () -> w.world.addAcademyContract(w.d(6), w.o(0)));
        }
        @Test void noSeatExitAfterSeasonsWithoutSeat(){
            TestWorld w = withYoungster();
            w.toStep(9);
            AcademyContract place = w.world.addAcademyContract(w.d(6), w.o(0));
            afterOneSeason(w, 0, 1, 2, 3, 4, 5);
            w.toStep(6);
            w.world.exitAcademy(place.getId(), AcademyExitReason.NO_SEAT);
            assertEquals(YEAR, place.getExitSeason());
            assertTrue(w.world.academyOf(w.d(6), YEAR + 1).isEmpty());
        }
        @Test void noSeatExitRefusedWithASeat(){
            TestWorld w = new TestWorld(rulesWithCareer(new CareerRules(1, 4, 1, 2, 23, 26, 2, 1, 3, 1, 23, 10, 0.10)));
            w.drivers.add(w.world.addDriver("Youngster", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.toStep(9);
            AcademyContract place = w.world.addAcademyContract(w.d(6), w.o(0));
            for(int i = 0; i < 5; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.signRace(w.d(6), w.t(2), 1);
            afterOneSeason(w, 0, 1, 2, 3, 4, 6);
            w.toStep(6);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.exitAcademy(place.getId(), AcademyExitReason.NO_SEAT));
            assertEquals("Driver 6 had a race seat in 2026", e.getMessage());
        }
        @Test void ageLimitNeedsTheAge(){
            TestWorld w = withYoungster();
            w.toStep(9);
            AcademyContract place = w.world.addAcademyContract(w.d(6), w.o(0));
            afterOneSeason(w, 0, 1, 2, 3, 4, 5);
            w.toStep(6);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.exitAcademy(place.getId(), AcademyExitReason.AGE_LIMIT));
            assertEquals("Drivers reach the academy age limit at 26", e.getMessage());
        }
        @Test void graduationNeedsOwnTierOneSeat(){
            TestWorld w = withYoungster();
            AcademyContract place = w.world.addAcademyContract(w.d(6), w.o(0));
            afterOneSeason(w, 0, 1, 2, 3, 4, 5);
            w.toStep(7);
            w.signFullGrid();   // everyone re-signs, so the market has no seat for the youngster
            w.toStep(12);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.exitAcademy(place.getId(), AcademyExitReason.GRADUATED));
            assertEquals("Graduation needs a tier-1 race seat with the organization's own team", e.getMessage());
        }
        @Test void graduationAfterTheMarket(){
            TestWorld w = withYoungster();
            AcademyContract place = w.world.addAcademyContract(w.d(6), w.o(0));
            afterOneSeason(w, 0, 1, 2, 3, 4, 5);
            w.signRace(w.d(6), w.t(0), 1);
            assertThrows(IllegalStateException.class, () -> w.world.exitAcademy(place.getId(), AcademyExitReason.GRADUATED));   // step 10: too early
            w.toStep(12);
            w.world.exitAcademy(place.getId(), AcademyExitReason.GRADUATED);
            assertEquals(AcademyExitReason.GRADUATED, place.getExitReason().get());
        }
        @Test void droppedNeedsUnderperformance(){
            TestWorld w = new TestWorld(rulesWithCareer(new CareerRules(1, 4, 1, 2, 23, 26, 2, 1, 3, 1, 23, 10, 0.10)));
            w.drivers.add(w.world.addDriver("Prospect", 2008, Nationality.GBR, Gender.MALE, 2.0, TestWorld.NEUTRAL, false));
            w.toStep(9);
            AcademyContract place = w.world.addAcademyContract(w.d(6), w.o(0));
            w.toStep(9);
            AcademyContract steady = w.world.addAcademyContract(addYoung(w), w.o(1));
            for(int i = 0; i < 5; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.signRace(w.d(6), w.t(2), 1);
            afterOneSeason(w, 0, 1, 2, 3, 4, 6);
            // Driver 6 (2.0 + team 1.3 = 3.3) was expected 1st and finished 6th
            w.toStep(6);
            w.world.exitAcademy(place.getId(), AcademyExitReason.DROPPED);
            assertEquals(AcademyExitReason.DROPPED, place.getExitReason().get());
            // Driver 7 never raced, so has no expected position and cannot be dropped
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.exitAcademy(steady.getId(), AcademyExitReason.DROPPED));
            assertEquals("Dropping needs 1 underperforming seasons in a row", e.getMessage());
        }
        private long addYoung(TestWorld w){
            Driver young = w.world.addDriver("Young", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            w.drivers.add(young);
            return young.getId();
        }
        @Test void automaticReasonsAreRefused(){
            TestWorld w = withYoungster();
            w.toStep(9);
            AcademyContract place = w.world.addAcademyContract(w.d(6), w.o(0));
            afterOneSeason(w, 0, 1, 2, 3, 4, 5);
            assertThrows(IllegalArgumentException.class, () -> w.world.exitAcademy(place.getId(), AcademyExitReason.RETIRED));
            assertThrows(IllegalArgumentException.class, () -> w.world.exitAcademy(place.getId(), AcademyExitReason.ORGANIZATION_INACTIVE));
        }
    }

    @Nested class Lineups {
        private TestWorld started(){
            TestWorld w = fullGrid(new TestWorld());
            w.start(2);
            return w;
        }
        private static List<OptionalLong> seats(Long... drivers){
            List<OptionalLong> seats = new ArrayList<>();
            for(Long driver : drivers)
                seats.add(driver == null ? OptionalLong.empty() : OptionalLong.of(driver));
            return seats;
        }
        private static Driver youngster(TestWorld w, String name, double rating, long organizationId){
            Driver driver = w.world.addDriver(name, 2008, Nationality.GBR, Gender.MALE, rating, TestWorld.NEUTRAL, false);
            w.drivers.add(driver);
            w.toStep(9);
            w.world.addAcademyContract(driver.getId(), organizationId);
            return driver;
        }
        @Test void wholeRoundAtOnce(){
            TestWorld w = started();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.setLineups(Map.of(w.t(0), seats(w.d(0), w.d(1)))));
            assertEquals("Team 1 has no lineup for round 1", e.getMessage());
            assertTrue(w.world.lineupOf(w.t(0), YEAR, 1).isEmpty());   // nothing stored
            w.defaultLineups();
            assertEquals(3, w.world.lineups().size());
            Exception again = assertThrows(IllegalStateException.class, () -> w.defaultLineups());
            assertEquals("Lineups for round 1 are already set", again.getMessage());
        }
        @Test void onlyTeamsRacingThisRound(){
            TestWorld w = started();
            w.runRound();
            w.runRound();
            assertEquals(6, w.world.lineups().size());
        }
        @Test void seatCountMustMatchCarsPerTeam(){
            TestWorld w = started();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(w.d(0)))));
            assertEquals("A Formula lineup needs exactly 2 seats", e.getMessage());
        }
        @Test void availableContractedDriversMustRace(){
            TestWorld w = started();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(w.d(0), null))));
            assertEquals("Driver 1 is under contract and available, so they must race", e.getMessage());
        }
        @Test void strangersCannotRace(){
            TestWorld w = started();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(w.d(0), w.d(2)))));
            assertTrue(e.getMessage().startsWith("Driver 2"), e.getMessage());
        }
        @Test void injuredDriverReplacedByAcademyDriver(){
            TestWorld w = fullGrid(new TestWorld());
            youngster(w, "Youngster", 1.0, w.o(0));
            w.start(2);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(w.d(0), w.d(1)))));
            assertEquals("Driver 0 is absent (Injury)", e.getMessage());
            w.setLineups(Map.of(w.t(0), seats(w.d(6), w.d(1))));
            assertDoesNotThrow(() -> w.runRound(1, 2, 3, 4, 5, 6));
            assertEquals(1, w.world.completedRounds());
        }
        @Test void academyDriverBeforeEmptySeat(){
            TestWorld w = fullGrid(new TestWorld());
            youngster(w, "Youngster", 1.0, w.o(0));
            w.start(2);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(null, w.d(1)))));
            assertEquals("Team 0 must use academy driver 6 before leaving a seat empty", e.getMessage());
        }
        @Test void bestAcademyDriverByRating(){
            TestWorld w = fullGrid(new TestWorld());
            Driver weaker = youngster(w, "Weaker", 1.0, w.o(0));
            Driver stronger = youngster(w, "Stronger", 1.2, w.o(0));
            w.start(2);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(weaker.getId(), w.d(1)))));
            assertEquals("Team 0 must use its best available academy driver: driver 7 is rated above driver 6", e.getMessage());
            assertDoesNotThrow(() -> w.setLineups(Map.of(w.t(0), seats(stronger.getId(), w.d(1)))));
        }
        @Test void injuredAcademyDriversAreSkipped(){
            TestWorld w = fullGrid(new TestWorld());
            Driver weaker = youngster(w, "Weaker", 1.0, w.o(0));
            Driver stronger = youngster(w, "Stronger", 1.2, w.o(0));
            w.start(2);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            w.world.addAbsence(stronger.getId(), OptionalLong.empty(), YEAR, 1, AbsenceReason.ILLNESS);
            assertDoesNotThrow(() -> w.setLineups(Map.of(w.t(0), seats(weaker.getId(), w.d(1)))));
        }
        @Test void reserveBeforeAcademyDriver(){
            TestWorld w = fullGrid(new TestWorld());
            youngster(w, "Youngster", 2.0, w.o(0));
            w.drivers.add(w.world.addDriver("Reserve", 1995, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.signReserve(w.d(7), w.t(0));
            w.start(2);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.INJURY);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(w.d(6), w.d(1)))));
            assertEquals("Team 0 must call up its reserve, driver 7, first", e.getMessage());
            assertDoesNotThrow(() -> w.setLineups(Map.of(w.t(0), seats(w.d(7), w.d(1)))));
        }
        @Test void reserveRacingElsewhereMustStillBeCalledUp(){
            TestWorld w = fullGrid(TestWorld.sharedOrganization());
            w.signReserve(w.d(2), w.t(0));
            w.start(2);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.ILLNESS);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(null, w.d(1)))));
            assertEquals("Team 0 must call up its reserve, driver 2, first", e.getMessage());
            e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(w.d(2), w.d(1)), w.t(1), seats(null, w.d(3)))));
            assertEquals("Driver 2 races for team 1 this round; a call-up must be recorded first", e.getMessage());
        }
        // Driver 2 (team 1) is team 0's reserve and is called up; team 1 then calls up
        // its own organization's academy driver, like Lawson replacing Hadjar and Tsunoda replacing Lawson
        @Test void callUpChain(){
            TestWorld w = fullGrid(TestWorld.sharedOrganization());
            w.signReserve(w.d(2), w.t(0));
            Driver junior = youngster(w, "Junior", 1.0, w.o(0));   // team 1's organization
            w.start(2);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.ILLNESS);
            w.world.addAbsence(w.d(2), OptionalLong.of(w.t(1)), YEAR, 1, AbsenceReason.CALL_UP);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(w.d(2), w.d(1)), w.t(1), seats(null, w.d(3)))));
            assertEquals("Team 1 must use academy driver 6 before leaving a seat empty", e.getMessage());
            w.setLineups(Map.of(w.t(0), seats(w.d(2), w.d(1)), w.t(1), seats(junior.getId(), w.d(3))));
            assertDoesNotThrow(() -> w.runRound(1, 2, 3, 4, 5, 6));
        }
        @Test void callUpsMustBeUsed(){
            TestWorld w = fullGrid(TestWorld.sharedOrganization());
            w.signReserve(w.d(2), w.t(0));
            w.start(2);
            w.world.addAbsence(w.d(2), OptionalLong.of(w.t(1)), YEAR, 1, AbsenceReason.CALL_UP);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(1), seats(null, w.d(3)))));
            assertEquals("Driver 2 was called up but is not standing in for anyone in round 1", e.getMessage());
        }
        @Test void calledUpDriverCannotRaceForOwnTeam(){
            TestWorld w = fullGrid(TestWorld.sharedOrganization());
            w.signReserve(w.d(2), w.t(0));
            w.start(2);
            w.world.addAbsence(w.d(2), OptionalLong.of(w.t(1)), YEAR, 1, AbsenceReason.CALL_UP);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(1), seats(w.d(2), w.d(3)))));
            assertEquals("Driver 2 has been called up away from this team", e.getMessage());
        }
        @Test void nobodyRacesTwice(){
            TestWorld w = fullGrid(TestWorld.sharedOrganization());
            w.signReserve(w.d(2), w.t(0));
            w.start(2);
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.ILLNESS);
            w.world.addAbsence(w.d(2), OptionalLong.of(w.t(1)), YEAR, 1, AbsenceReason.CALL_UP);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(0), seats(w.d(2), w.d(1)), w.t(1), seats(w.d(2), w.d(3)))));
            assertEquals("Driver 2 is in more than one lineup for round 1", e.getMessage());
        }
    }

    @Nested class Absences {
        private TestWorld started(){
            TestWorld w = fullGrid(new TestWorld());
            w.drivers.add(w.world.addDriver("Free agent", 2000, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.start(3);
            return w;
        }
        @Test void startsWithTheNextRound(){
            TestWorld w = started();
            w.runRound();
            Absence absence = w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 3, AbsenceReason.INJURY);
            assertEquals(2, absence.getStartRound());
        }
        @Test void contractedDriverIsAbsentFromOwnTeam(){
            TestWorld w = started();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAbsence(w.d(0), OptionalLong.of(w.t(1)), YEAR, 1, AbsenceReason.INJURY));
            assertEquals("Driver 0 races for team 0, so the absence is from that team", e.getMessage());
            assertThrows(IllegalArgumentException.class, () -> w.world.addAbsence(w.d(0), OptionalLong.empty(), YEAR, 1, AbsenceReason.INJURY));
        }
        @Test void freeAgentsCanBeInjured(){
            TestWorld w = started();
            assertDoesNotThrow(() -> w.world.addAbsence(w.d(6), OptionalLong.empty(), YEAR + 1, 2, AbsenceReason.INJURY));
            assertThrows(IllegalArgumentException.class, () -> w.world.addAbsence(w.d(6), OptionalLong.empty(), YEAR, 1, AbsenceReason.CALL_UP));
        }
        @Test void cannotEndAfterTheLastRound(){
            TestWorld w = started();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 4, AbsenceReason.INJURY));
            assertEquals("The 2026 season has only 3 rounds", e.getMessage());
        }
        @Test void noOverlaps(){
            TestWorld w = started();
            w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 2, AbsenceReason.INJURY);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 1, AbsenceReason.ILLNESS));
            assertEquals("Driver 0 is already absent for part of that time", e.getMessage());
        }
        @Test void onlyDuringASeason(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> w.world.addAbsence(w.d(0), OptionalLong.empty(), YEAR, 1, AbsenceReason.INJURY));
        }
    }

    @Nested class RaceResults {
        private TestWorld readyToRace(boolean bonuses){
            TestWorld w = fullGrid(new TestWorld());
            if(bonuses)
                w.world.changeScoringSystem(w.formula.getId(), w.bonus.getId());
            w.start(2);
            w.defaultLineups();
            return w;
        }
        @Test void validResultIsStored(){
            TestWorld w = readyToRace(false);
            RaceResult result = w.world.addRaceResult(w.formula.getId(), w.entries(w.formula.getId(), w.orderRolls(w.formula.getId(), w.d(5), w.d(4), w.d(3), w.d(2), w.d(1), w.d(0))));
            assertEquals(YEAR, result.getSeason());
            assertEquals(1, result.getRound());
            assertEquals(60, result.getTotalLaps());
            assertEquals(w.d(5), result.winner().get().driverId());
            assertEquals(Optional.of(result), w.world.resultOf(w.formula.getId(), YEAR, 1));
            assertEquals(1, w.world.completedRounds());
        }
        @Test void everyTeamNeedsALineup(){
            TestWorld w = fullGrid(new TestWorld());
            w.start(1);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), List.of()));
            assertEquals("Team 0 has no lineup for round 1", e.getMessage());
        }
        @Test void entriesMustMatchLineups(){
            TestWorld w = readyToRace(false);
            List<RaceEntry> entries = new ArrayList<>(w.entries(w.formula.getId(), Map.of()));
            entries.remove(entries.size() - 1);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), entries));
            assertEquals("Entries must be exactly the drivers and teams in the round's lineups", e.getMessage());
        }
        @Test void ratingsMustBeTheSnapshot(){
            TestWorld w = readyToRace(false);
            List<RaceEntry> entries = new ArrayList<>(w.entries(w.formula.getId(), Map.of()));
            entries.set(0, TestWorld.withDriverRating(entries.get(0), 2.5));
            assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), entries));
        }
        @Test void statusMustMatchRaceRoll(){
            TestWorld w = readyToRace(false);
            List<RaceEntry> entries = new ArrayList<>(w.entries(w.formula.getId(), Map.of()));
            entries.set(0, TestWorld.withRolls(entries.get(0), entries.get(0).qualifyingRoll(), OptionalInt.of(5)));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), entries));
            assertTrue(e.getMessage().endsWith("race roll of 5 gives DNF, not classified") || e.getMessage().contains("race roll of 5"), e.getMessage());
        }
        @Test void qualifyingRollOfOneIsADnq(){
            TestWorld w = readyToRace(false);
            List<RaceEntry> entries = new ArrayList<>(w.entries(w.formula.getId(), Map.of()));
            entries.set(0, TestWorld.withRolls(entries.get(0), 1, entries.get(0).raceRoll()));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), entries));
            assertTrue(e.getMessage().endsWith("qualifying roll is a DNQ"), e.getMessage());
        }
        @Test void rollsWithinTheDie(){
            TestWorld w = readyToRace(false);
            List<RaceEntry> entries = new ArrayList<>(w.entries(w.formula.getId(), Map.of()));
            entries.set(0, TestWorld.withRolls(entries.get(0), 101, entries.get(0).raceRoll()));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), entries));
            assertEquals("Qualifying rolls must be between 1 and 100", e.getMessage());
        }
        @Test void dnqsAreAccepted(){
            TestWorld w = readyToRace(false);
            Map<Long, int[]> rolls = new java.util.LinkedHashMap<>(w.orderRolls(w.formula.getId(), w.d(0), w.d(1), w.d(2), w.d(3), w.d(4), w.d(5)));
            rolls.put(w.d(5), new int[]{1, 50});
            rolls.put(w.d(4), new int[]{50, 2});
            RaceResult result = w.world.addRaceResult(w.formula.getId(), w.entries(w.formula.getId(), rolls));
            assertEquals(FinishStatus.DNQ, result.entryFor(w.d(5)).get().status());
            assertEquals(FinishStatus.DSQ, result.entryFor(w.d(4)).get().status());
        }
        @Test void pointsMustMatchScoringSystem(){
            TestWorld w = readyToRace(false);
            List<RaceEntry> entries = new ArrayList<>(w.entries(w.formula.getId(), Map.of()));
            entries.set(0, TestWorld.withPoints(entries.get(0), entries.get(0).points() + 1, false));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), entries));
            assertTrue(e.getMessage().endsWith("should have 10 points"), e.getMessage());
        }
        @Test void bonusesForPoleAndFastestLap(){
            TestWorld w = readyToRace(true);
            RaceResult result = w.world.addRaceResult(w.formula.getId(), w.entries(w.formula.getId(), w.orderRolls(w.formula.getId(), w.d(0), w.d(1), w.d(2), w.d(3), w.d(4), w.d(5))));
            RaceEntry winner = result.winner().get();
            assertEquals(w.d(0), winner.driverId());
            assertTrue(winner.pole());
            assertTrue(winner.fastestLap());
            assertEquals(12, winner.points());
        }
        @Test void fastestLapMustBeAwarded(){
            TestWorld w = readyToRace(true);
            List<RaceEntry> entries = new ArrayList<>(w.entries(w.formula.getId(), w.orderRolls(w.formula.getId(), w.d(0), w.d(1), w.d(2), w.d(3), w.d(4), w.d(5))));
            entries.set(0, TestWorld.withPoints(entries.get(0), 11, false));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), entries));
            assertEquals("Somebody must have fastest lap", e.getMessage());
        }
        @Test void fastestLapOutsideCutoffGoesToNobody(){
            TestWorld w = readyToRace(true);
            Map<Long, int[]> rolls = new java.util.LinkedHashMap<>();
            for(int i = 0; i < 5; i++)
                rolls.put(w.d(i), new int[]{50, 99});
            rolls.put(w.d(5), new int[]{50, 100});
            List<RaceEntry> entries = w.entries(w.formula.getId(), rolls);
            RaceEntry last = entries.get(5);
            assertEquals(w.d(5), last.driverId());
            assertFalse(entries.stream().anyMatch(RaceEntry::fastestLap));
            List<RaceEntry> tampered = new ArrayList<>(entries);
            tampered.set(5, TestWorld.withPoints(last, last.points() + 1, true));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), tampered));
            assertEquals("A fastest lap outside the cutoff means nobody gets it", e.getMessage());
            assertDoesNotThrow(() -> w.world.addRaceResult(w.formula.getId(), entries));
        }
        @Test void fastestLapToTheHighestRoll(){
            TestWorld w = readyToRace(true);
            List<RaceEntry> entries = new ArrayList<>(w.entries(w.formula.getId(), w.orderRolls(w.formula.getId(), w.d(0), w.d(1), w.d(2), w.d(3), w.d(4), w.d(5))));
            entries.set(0, TestWorld.withPoints(entries.get(0), 11, false));
            entries.set(1, TestWorld.withPoints(entries.get(1), entries.get(1).points() + 1, true));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addRaceResult(w.formula.getId(), entries));
            assertEquals("Fastest lap goes to the highest race roll, then the highest effective rating", e.getMessage());
        }
    }

    @Nested class Standings {
        // Race 1: 5, 4, 0, 1, 2, 3. Race 2: 0, 4, 1, 2, 5, 3.
        // Points: 0 = 14, 4 = 12, 5 = 12 (5 has a win, so countback puts 5 ahead), 1 = 7, 2 = 5, 3 = 2
        private TestWorld countback(){
            TestWorld w = fullGrid(new TestWorld());
            w.start(2);
            w.runRound(w.d(5), w.d(4), w.d(0), w.d(1), w.d(2), w.d(3));
            w.runRound(w.d(0), w.d(4), w.d(1), w.d(2), w.d(5), w.d(3));
            return w;
        }
        // Race 1: 5, 4, 0, 1, 2, 3. Race 2: 4, 5, 0, 1, 2, 3. Drivers 4 and 5 level on everything.
        private TestWorld deadHeat(){
            TestWorld w = fullGrid(new TestWorld());
            w.start(2);
            w.runRound(w.d(5), w.d(4), w.d(0), w.d(1), w.d(2), w.d(3));
            w.runRound(w.d(4), w.d(5), w.d(0), w.d(1), w.d(2), w.d(3));
            return w;
        }
        @Test void countbackBreaksPointsTies(){
            TestWorld w = countback();
            List<RankedStanding> table = w.world.liveDriverStandings(w.formula.getId());
            assertEquals(List.of(w.d(0), w.d(5), w.d(4), w.d(1), w.d(2), w.d(3)), table.stream().map(RankedStanding::id).toList());
            assertEquals(List.of(1, 2, 3, 4, 5, 6), table.stream().map(RankedStanding::position).toList());
            w.world.closeSeason(new FixedDiceRoller());
            assertEquals(2, w.world.season(YEAR).finalStandings(w.formula.getId()).get().driverPosition(w.d(5)));
        }
        @Test void exactTiesShareLivePositions(){
            TestWorld w = deadHeat();
            List<RankedStanding> table = w.world.liveDriverStandings(w.formula.getId());
            assertEquals(new RankedStanding(w.d(4), 16, 1), table.get(0));
            assertEquals(new RankedStanding(w.d(5), 16, 1), table.get(1));
            assertEquals(3, table.get(2).position());
        }
        @Test void closingDrawsExactTies(){
            TestWorld w = deadHeat();
            FixedDiceRoller dice = new FixedDiceRoller().rolls(2);
            w.world.closeSeason(dice);
            assertTrue(dice.isUsedUp());
            SeriesStandings standings = w.world.season(YEAR).finalStandings(w.formula.getId()).get();
            assertEquals(w.d(5), standings.driverChampion());
            assertEquals(w.t(2), standings.teamChampion());
        }
        @Test void teamTablesIncludeEveryTeam(){
            TestWorld w = new TestWorld();
            w.signRace(w.d(0), w.t(0), 1);
            w.start(1);
            w.runRound(w.d(0));
            assertEquals(3, w.world.liveTeamStandings(w.formula.getId()).size());
        }
        @Test void closingNeedsEveryRound(){
            TestWorld w = fullGrid(new TestWorld());
            w.start(2);
            w.runRound();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.closeSeason(new FixedDiceRoller()));
            assertEquals("Round 2 of 2026 has not finished", e.getMessage());
        }
        @Test void careerStatsCombineCacheAndLiveSeason(){
            TestWorld w = countback();
            CareerStats live = w.world.careerStats(w.d(5));
            assertEquals(new CareerStats(2, 1, 1, 0, 1, 12, 0), live);   // highest roll in race 1, so fastest lap
            w.world.closeSeason(new FixedDiceRoller());
            assertEquals(new CareerStats(2, 1, 2, 2, 0, 14, 1), w.world.careerStats(w.d(0)));   // best qualifier both times
            assertEquals(live, w.world.careerStats(w.d(5)));
        }
    }

    @Nested class BarredChampions {
        private TestWorld juniorChampion(){
            TestWorld w = new TestWorld();
            w.addJunior();
            for(int i = 0; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            for(int i = 0; i < 6; i++)
                w.world.addSeatContract(w.d(6 + i), w.t(3 + i / 2), ContractType.RACE, YEAR + 1, TestWorld.salaries(2, TestWorld.MIN_SALARY), false, false, Optional.empty());
            w.start(1);
            w.runRound(Map.of(w.world.allSeries().stream().toList().get(1).getId(), new long[]{w.d(6), w.d(7), w.d(8), w.d(9), w.d(10), w.d(11)}));
            w.world.closeSeason(new FixedDiceRoller());
            return w;
        }
        @Test void championBarredAtAndBelowTheirTier(){
            TestWorld w = juniorChampion();
            long junior = w.teams.get(3).getSeriesId();
            assertTrue(w.world.isBarred(w.d(6), junior));
            assertFalse(w.world.isBarred(w.d(6), w.formula.getId()));
            assertFalse(w.world.isBarred(w.d(7), junior));
        }
        @Test void barredChampionCannotStandIn(){
            TestWorld w = juniorChampion();
            w.toStep(6);
            w.world.terminateContract(w.world.raceContractOf(w.d(6), YEAR + 1, 1).get().getId(), ContractEndReason.BARRED_CHAMPION);
            w.toStep(9);
            w.world.addAcademyContract(w.d(6), w.o(2));
            for(int i = 0; i < 6; i++)
                w.signRace(w.d(i), w.t(i / 2), 1);
            w.start(1);
            w.world.addAbsence(w.d(10), OptionalLong.of(w.t(5)), YEAR + 1, 1, AbsenceReason.INJURY);
            List<OptionalLong> withChampion = List.of(OptionalLong.of(w.d(6)), OptionalLong.of(w.d(11)));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.setLineups(Map.of(w.t(5), withChampion)));
            assertEquals("Driver 6 is a champion barred from Junior", e.getMessage());
            assertDoesNotThrow(() -> w.setLineups(Map.of(w.t(5), List.of(OptionalLong.empty(), OptionalLong.of(w.d(11))))));
        }
        @Test void topTierChampionsAreNeverBarred(){
            TestWorld w = juniorChampion();
            assertFalse(w.world.isBarred(w.d(0), w.formula.getId()));
        }
        @Test void barredContractEndsAndCannotBeSigned(){
            TestWorld w = juniorChampion();
            SeatContract contract = w.world.raceContractOf(w.d(6), YEAR + 1, 1).get();
            SeatContract other = w.world.raceContractOf(w.d(7), YEAR + 1, 1).get();
            w.toStep(6);
            assertThrows(IllegalArgumentException.class, () -> w.world.terminateContract(other.getId(), ContractEndReason.BARRED_CHAMPION));
            w.toStep(6);
            w.world.terminateContract(contract.getId(), ContractEndReason.BARRED_CHAMPION);
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(6), w.t(5), 1));
            assertEquals("Driver 6 is a champion barred from Junior", e.getMessage());
            assertDoesNotThrow(() -> w.signRace(w.d(6), w.t(0), 1));
        }
    }

    @Nested class FoldsAndRetirements {
        private TestWorld withTwoSeasonDealsAndAcademy(){
            TestWorld w = new TestWorld();
            w.drivers.add(w.world.addDriver("Youngster", 2008, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.toStep(9);
            w.world.addAcademyContract(w.d(6), w.o(2));
            for(int i = 0; i < 6; i++)
                w.world.addSeatContract(w.d(i), w.t(i / 2), ContractType.RACE, YEAR + 1, TestWorld.salaries(2, TestWorld.MIN_SALARY), false, false, Optional.empty());
            return afterOneSeason(w, 0, 1, 2, 3, 4, 5);
        }
        @Test void foldEndsContractsAndOrganization(){
            TestWorld w = withTwoSeasonDealsAndAcademy();
            SeatContract contract = w.world.raceContractOf(w.d(4), YEAR + 1, 1).get();
            w.fold(w.t(2));
            assertEquals(TeamStatus.FOLDED, w.teams.get(2).getStatus());
            assertEquals(YEAR, w.teams.get(2).getFoldedSeason());
            assertEquals(ContractEndReason.TEAM_FOLDED, contract.getEndReason().get());
            assertEquals(DriverStatus.FREE_AGENT, w.drivers.get(4).getStatus());
            assertFalse(w.orgs.get(2).isActive());
            assertEquals(AcademyExitReason.ORGANIZATION_INACTIVE, w.world.academyOf(w.d(6), YEAR).get().getExitReason().get());
            assertThrows(IllegalArgumentException.class, () -> w.world.foldTeam(w.t(2)));
        }
        @Test void organizationWithTeamsLeftStaysActive(){
            TestWorld w = new TestWorld();
            Team second = w.world.addStartingTeam("B Team", w.formula.getId(), w.o(0), Nationality.GBR, 1.2, TestWorld.NEUTRAL);
            afterOneSeason(fullGrid(w), 0, 1, 2, 3, 4, 5);
            w.fold(second.getId());
            assertTrue(w.orgs.get(0).isActive());
        }
        @Test void retirementEndsEverything(){
            TestWorld w = withTwoSeasonDealsAndAcademy();
            SeatContract contract = w.world.raceContractOf(w.d(0), YEAR + 1, 1).get();
            w.toStep(3);
            w.world.retireDriver(w.d(0));
            assertEquals(DriverStatus.RETIRED, w.drivers.get(0).getStatus());
            assertEquals(YEAR, w.drivers.get(0).getRetiredSeason());
            assertEquals(ContractEndReason.RETIRED, contract.getEndReason().get());
            assertThrows(IllegalArgumentException.class, () -> w.world.retireDriver(w.d(0)));
        }
        @Test void retiredAcademyDriverLeavesAcademy(){
            TestWorld w = withTwoSeasonDealsAndAcademy();
            w.toStep(3);
            w.world.retireDriver(w.d(6));
            assertEquals(AcademyExitReason.RETIRED, w.world.academyOf(w.d(6), YEAR).get().getExitReason().get());
        }
        @Test void retiredDriversLeaveTheNextSnapshot(){
            TestWorld w = withTwoSeasonDealsAndAcademy();
            w.toStep(3);
            w.world.retireDriver(w.d(6));
            Season next = w.start(1);
            assertTrue(next.startingDriverRating(w.d(6)).isEmpty());
        }
        @Test void offseasonRatingChanges(){
            TestWorld w = withTwoSeasonDealsAndAcademy();
            w.toStep(2);
            w.world.changeDriverRating(w.d(1), 1.9);
            w.toStep(2);
            w.world.changeCarParts(w.t(1), new CarParts(2.4, 2.029, 1.5));
            assertEquals(1.9, w.drivers.get(1).getRating());
            assertEquals(2.0, w.teams.get(1).getRating());
            assertEquals(0.09, w.teams.get(1).getTrackAdjustments().getAdjustment(TrackType.OVAL));
            assertEquals(1.4, w.world.season(YEAR).startingTeamRating(w.t(1)).get().rating());
        }
    }

    @Nested class Management {
        // Organization 3 (Strategic) owns teams 3 and 4 in Formula alongside teams 0-2
        private TestWorld world(){
            TestWorld w = new TestWorld();
            Organization strategic = w.world.addOrganization("Strategic", ManagementStyle.STRATEGIC, 10_000_000);
            w.orgs.add(strategic);
            w.teams.add(w.world.addStartingTeam("S1", w.formula.getId(), strategic.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL));
            w.teams.add(w.world.addStartingTeam("S2", w.formula.getId(), strategic.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL));
            return afterOneSeason(fullGrid(w), 0, 1, 2, 3, 4, 5);
        }
        @Test void cutIsReadFromTheWorld(){
            TestWorld w = world();
            w.toStep(4);
            assertThrows(IllegalArgumentException.class, () -> w.world.changeManagementStyle(w.o(3), ManagementStyle.CAUTIOUS));
            w.fold(w.t(4));
            w.toStep(4);
            w.world.changeManagementStyle(w.o(3), ManagementStyle.CAUTIOUS);
            assertEquals(ManagementStyle.CAUTIOUS, w.orgs.get(3).getManagementStyle());
        }
        @Test void oneStepPerOffseason(){
            TestWorld w = world();
            w.toStep(4);
            w.world.changeManagementStyle(w.o(0), ManagementStyle.QUESTIONABLE);
            assertThrows(IllegalStateException.class, () -> w.world.changeManagementStyle(w.o(0), ManagementStyle.NEUTRAL));
        }
        @Test void onlyInTheOffseason(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> w.world.changeManagementStyle(w.o(0), ManagementStyle.CAUTIOUS));
        }
        @Test void balanceAdjustsAnyTime(){
            TestWorld w = new TestWorld();
            w.world.adjustBalance(w.o(0), -12_000_000);
            assertEquals(-2_000_000, w.orgs.get(0).getBalance());
        }
    }
}
