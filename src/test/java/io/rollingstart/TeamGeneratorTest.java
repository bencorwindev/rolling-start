package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.TeamGenerator;
import io.rollingstart.engine.TeamGenerator.TeamDetails;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class TeamGeneratorTest {
    // Basic world one season in (teams rated 1.5, 1.4, 1.3 in a 3-5 team series)
    private static TestWorld offseason(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(1);
        w.runRound();
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        return w;
    }

    // World rolls the plan; the generator only founds teams from it
    @Nested class Planning {
        @Test void expansionRoll(){
            TestWorld w = offseason();
            w.toStep(4);
            // Two open places (3 of 5 teams): each rolls 10%; the first succeeds, the second doesn't
            assertEquals(List.of(new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.EXPANSION)), w.world.planNewTeams(new FixedDiceRoller().fractions(0.05, 0.5)));
            TestWorld unlucky = offseason();
            unlucky.toStep(4);
            assertEquals(List.of(), unlucky.world.planNewTeams(new FixedDiceRoller().fractions(0.5, 0.5)));
            TestWorld both = offseason();
            both.toStep(4);
            assertEquals(2, both.world.planNewTeams(new FixedDiceRoller().fractions(0.05, 0.05)).size());
        }
        @Test void requiredTeamsBelowMinimumWithoutARoll(){
            TestWorld w = offseason();
            w.fold(w.t(2));
            FixedDiceRoller dice = new FixedDiceRoller();
            assertEquals(List.of(new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.REQUIRED)), w.world.planNewTeams(dice));
        }
        @Test void noExpansionAtMaximum(){
            TestWorld w = offseason();
            assertEquals(2, w.planExpansion().size());   // both open places
            w.world.addExpansionTeam("Four", w.formula.getId(), w.o(0), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            w.world.addExpansionTeam("Five", w.formula.getId(), w.o(0), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            w.signFullGrid();
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(3)));
            assertEquals(List.of(), w.planExpansion());
        }
        @Test void onlyInStepFour(){
            assertThrows(IllegalStateException.class, () -> new TestWorld().world.planNewTeams(new RandomDiceRoller()));
        }
        @Test void foundingNeedsAPlannedTeam(){
            TestWorld w = offseason();
            w.plan();
            Exception e = assertThrows(IllegalStateException.class, () -> new TeamGenerator(new RandomDiceRoller()).found(w.world,
                new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.EXPANSION), TeamDetails.existing("Gatecrasher", Nationality.GBR, w.o(0))));
            assertEquals("That team isn't in this offseason's plan", e.getMessage());
        }
    }

    @Nested class Founding {
        @Test void requiredTeamClusteredAroundCenter(){
            TestWorld w = offseason();
            w.fold(w.t(2));
            FixedDiceRoller dice = new FixedDiceRoller().fractions(0.5, 0.5).rolls(1, 1);   // rating 1.5; balanced car
            w.plan();
            Team team = new TeamGenerator(dice).found(w.world, new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.REQUIRED),
                TeamDetails.existing("Phoenix", Nationality.ITA, w.o(0)));
            assertEquals(1.5, team.getRating());
            assertEquals(TestWorld.NEUTRAL, team.getTrackAdjustments());
            assertEquals("Phoenix", team.getName());
            assertEquals(YEAR + 1, team.getFirstSeason());
            assertTrue(dice.isUsedUp());
        }
        @Test void expansionTeamBelowSeriesAverage(){
            TestWorld w = offseason();   // average 1.4
            FixedDiceRoller middling = new FixedDiceRoller().fractions(0.5, 0.5).rolls(1, 1);
            w.planExpansion();
            Team team = new TeamGenerator(middling).found(w.world, new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.EXPANSION),
                TeamDetails.existing("Upstart", Nationality.USA, w.o(1)));
            assertEquals(1.2, team.getRating());   // 0.2 below the average
        }
        @Test void expansionTeamNeverReachesTheAverage(){
            TestWorld w = offseason();
            FixedDiceRoller lucky = new FixedDiceRoller().fractions(0.999, 0.999).rolls(1, 1);   // +0.6 would give 1.8
            w.planExpansion();
            Team team = new TeamGenerator(lucky).found(w.world, new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.EXPANSION),
                TeamDetails.existing("Upstart", Nationality.USA, w.o(1)));
            assertEquals(1.39, team.getRating());
        }
        @Test void newOrganizationGetsStyleAndBalance(){
            TestWorld w = offseason();
            // Style weights 1/3/8/12/8/4/2/1 over 39: roll 13 lands on Neutral
            FixedDiceRoller dice = new FixedDiceRoller().rolls(13, 1, 1).fractions(0.5, 0.5);
            w.planExpansion();
            Team team = new TeamGenerator(dice).found(w.world, new PlannedTeam(w.formula.getId(), PlannedTeam.Kind.EXPANSION),
                TeamDetails.withNewOrganization("Upstart", Nationality.USA, "Upstart Holdings"));
            Organization owner = w.world.organization(team.getOrganizationId());
            assertEquals("Upstart Holdings", owner.getName());
            assertEquals(ManagementStyle.NEUTRAL, owner.getManagementStyle());
            assertEquals(1_000_000, owner.getBalance());   // 2 x the $500k threshold
            assertEquals(YEAR + 1, owner.getFoundedSeason());
        }
        @Test void startingBalanceFollowsTheSeries(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            assertEquals(1_000_000, TeamGenerator.startingBalance(w.world, w.formula.getId()));
            assertEquals(350_000, TeamGenerator.startingBalance(w.world, junior.getId()));
        }
        @Test void styleBellCurveCenteredOnNeutral(){
            TeamGenerator generator = new TeamGenerator(new RandomDiceRoller(new Random(3)));
            int[] counts = new int[ManagementStyle.values().length];
            for(int i = 0; i < 3900; i++)
                counts[generator.managementStyle(GenerationRules.defaults()).ordinal()]++;
            assertTrue(counts[ManagementStyle.NEUTRAL.ordinal()] > counts[ManagementStyle.STRATEGIC.ordinal()]);
            assertTrue(counts[ManagementStyle.STRATEGIC.ordinal()] > 4 * counts[ManagementStyle.RECKLESS.ordinal()]);
        }
        @Test void foundAllAsksForEachName(){
            TestWorld w = offseason();
            w.fold(w.t(2));
            w.plan();
            List<Team> teams = new TeamGenerator(new RandomDiceRoller(new Random(4))).foundAll(w.world,
                (world, series, kind) -> TeamDetails.existing(series.getName() + " " + kind, Nationality.FRA, w.o(0)));
            assertEquals("Formula REQUIRED", teams.get(0).getName());
        }
        @Test void startingTeamsAreRolledDuringSetup(){
            World world = new World(Rules.defaults(), YEAR);
            Pyramid pyramid = world.addPyramid("World", 1.0);
            ScoringSystem simple = world.addScoringSystem("Simple", List.of(10, 6, 4), 0, 0, 0);
            Series formula = world.addSeries("Formula", pyramid.getID(), 1, 2, 3, 3, simple.getId(), RaceLength.laps(10));
            TeamGenerator generator = new TeamGenerator(new RandomDiceRoller(new Random(5)));
            Team first = generator.foundStartingTeam(world, formula.getId(), TeamDetails.withNewOrganization("Alpha", Nationality.GBR, "Alpha Group"));
            assertTrue(first.getRating() >= 0.5 && first.getRating() <= 2.5);
            assertEquals("Alpha Group", world.organization(first.getOrganizationId()).getName());
            generator.foundStartingTeam(world, formula.getId(), TeamDetails.existing("Alpha B", Nationality.GBR, first.getOrganizationId()));
            generator.foundStartingTeam(world, formula.getId(), TeamDetails.withNewOrganization("Beta", Nationality.ITA, "Beta Group"));
            int organizations = world.organizations().size();
            assertThrows(IllegalStateException.class, () -> generator.foundStartingTeam(world, formula.getId(), TeamDetails.withNewOrganization("Gamma", Nationality.FRA, "Gamma Group")));
            assertEquals(organizations, world.organizations().size());   // a full series leaves no organization behind
        }
        // 1.3: the same team in other series, under its organization, each copy rolled on its own
        @Test void aTeamCanBeCopiedToOtherSeries(){
            World world = new World(Rules.defaults(), YEAR);
            Pyramid pyramid = world.addPyramid("World", 1.0);
            Pyramid sports = world.addPyramid("Sports", 0.7);
            ScoringSystem simple = world.addScoringSystem("Simple", List.of(10, 6, 4), 0, 0, 0);
            Series formula = world.addSeries("Formula", pyramid.getID(), 1, 2, 3, 5, simple.getId(), RaceLength.laps(10));
            Series stock = world.addSeries("Stock", sports.getID(), 1, 2, 3, 5, simple.getId(), RaceLength.laps(10));
            Series full = world.addSeries("Full", pyramid.getID(), 2, 2, 3, 3, simple.getId(), RaceLength.laps(10));
            TeamGenerator generator = new TeamGenerator(new RandomDiceRoller(new Random(7)));
            Team penske = generator.foundStartingTeam(world, formula.getId(), TeamDetails.withNewOrganization("Penske", Nationality.USA, "Penske Group"));
            for(int i = 0; i < 3; i++)
                generator.foundStartingTeam(world, full.getId(), TeamDetails.withNewOrganization("Filler " + i, Nationality.GBR, "Filler " + i));
            int teams = world.teams().size();
            assertThrows(IllegalStateException.class, () -> generator.copyStartingTeam(world, penske.getId(), List.of(stock.getId(), full.getId())));
            assertEquals(teams, world.teams().size());   // nothing founded when one series is full
            assertThrows(IllegalArgumentException.class, () -> generator.copyStartingTeam(world, penske.getId(), List.of(formula.getId())));
            List<Team> copies = generator.copyStartingTeam(world, penske.getId(), List.of(stock.getId()));
            Team copy = copies.get(0);
            assertEquals("Penske", copy.getName());
            assertEquals(Nationality.USA, copy.getNationality());
            assertEquals(penske.getOrganizationId(), copy.getOrganizationId());
            assertEquals(stock.getId(), copy.getSeriesId());
        }
        // 1.3: random starting teams, each with its own new organization, up to the series' room
        @Test void randomTeamsFillUpToTheMaximum(){
            World world = new World(Rules.defaults(), YEAR);
            Pyramid pyramid = world.addPyramid("World", 1.0);
            ScoringSystem simple = world.addScoringSystem("Simple", List.of(10, 6, 4), 0, 0, 0);
            Series formula = world.addSeries("Formula", pyramid.getID(), 1, 2, 3, 5, simple.getId(), RaceLength.laps(10));
            TeamGenerator generator = new TeamGenerator(new RandomDiceRoller(new Random(3)));
            assertThrows(IllegalStateException.class, () -> generator.randomStartingTeams(world, formula.getId(), 6, TestWorld.NAMES));
            assertThrows(IllegalArgumentException.class, () -> generator.randomStartingTeams(world, formula.getId(), 0, TestWorld.NAMES));
            assertEquals(0, world.teams().size());
            List<Team> teams = generator.randomStartingTeams(world, formula.getId(), 5, TestWorld.NAMES);
            assertEquals(5, world.activeTeamsIn(formula.getId()).size());
            assertEquals(5, world.organizations().size());
            assertEquals(5, teams.stream().map(Team::getName).distinct().count());
            for(Team t : teams){
                assertTrue(t.getName().contains(" Racing"), t.getName());
                assertTrue(world.organization(t.getOrganizationId()).getName().contains(" Motorsport"));
            }
            assertThrows(IllegalStateException.class, () -> generator.randomStartingTeams(world, formula.getId(), 1, TestWorld.NAMES));
        }
        @Test void removingAStartingTeamRenumbersTheRest(){
            World world = new World(Rules.defaults(), YEAR);
            Pyramid pyramid = world.addPyramid("World", 1.0);
            ScoringSystem simple = world.addScoringSystem("Simple", List.of(10, 6, 4), 0, 0, 0);
            Series formula = world.addSeries("Formula", pyramid.getID(), 1, 2, 3, 5, simple.getId(), RaceLength.laps(10));
            TeamGenerator generator = new TeamGenerator(new RandomDiceRoller(new Random(6)));
            Team alpha = generator.foundStartingTeam(world, formula.getId(), TeamDetails.withNewOrganization("Alpha", Nationality.GBR, "Alpha Group"));
            generator.foundStartingTeam(world, formula.getId(), TeamDetails.withNewOrganization("Typo", Nationality.ITA, "Typo Group"));
            generator.foundStartingTeam(world, formula.getId(), TeamDetails.existing("Alpha B", Nationality.GBR, alpha.getOrganizationId()));
            generator.foundStartingTeam(world, formula.getId(), TeamDetails.withNewOrganization("Gamma", Nationality.FRA, "Gamma Group"));
            world.removeStartingTeam(1);   // "Typo", its organization's only team
            assertEquals(List.of("Alpha", "Alpha B", "Gamma"), world.teams().stream().map(Team::getName).toList());
            assertEquals(List.of(0L, 1L, 2L), world.teams().stream().map(Team::getId).toList());
            assertEquals(List.of("Alpha Group", "Gamma Group"), world.organizations().stream().map(Organization::getName).toList());
            assertEquals("Gamma Group", world.organization(world.team(2).getOrganizationId()).getName());
            world.removeStartingTeam(0);   // Alpha Group keeps Alpha B
            assertEquals(2, world.organizations().size());
            assertEquals("Alpha Group", world.organization(world.team(0).getOrganizationId()).getName());
            // Saves still load (IDs consecutive)
            assertEquals(2, World.restore(world.toSave()).teams().size());
        }
        // Formula (tier 1) over Feeder A and Feeder B (both tier 2) over Junior (tier 3)
        @Test void removingASeriesTakesItsTeamsAndKeepsTheLadder(){
            World world = new World(Rules.defaults(), YEAR);
            Pyramid pyramid = world.addPyramid("World", 1.0);
            ScoringSystem simple = world.addScoringSystem("Simple", List.of(10, 6, 4), 0, 0, 0);
            Series formula = world.addSeries("Formula", pyramid.getID(), 1, 2, 3, 5, simple.getId(), RaceLength.laps(10));
            Series feederA = world.addSeries("Feeder A", pyramid.getID(), 2, 2, 3, 5, simple.getId(), RaceLength.laps(10));
            world.addSeries("Feeder B", pyramid.getID(), 2, 2, 3, 5, simple.getId(), RaceLength.laps(10));
            world.addSeries("Junior", pyramid.getID(), 3, 2, 3, 5, simple.getId(), RaceLength.laps(10));
            TeamGenerator generator = new TeamGenerator(new RandomDiceRoller(new Random(7)));
            Team big = generator.foundStartingTeam(world, formula.getId(), TeamDetails.withNewOrganization("Big", Nationality.GBR, "Big Group"));
            generator.foundStartingTeam(world, feederA.getId(), TeamDetails.existing("Big Feeder", Nationality.GBR, big.getOrganizationId()));
            generator.foundStartingTeam(world, feederA.getId(), TeamDetails.withNewOrganization("Small", Nationality.ITA, "Small Group"));
            generator.foundStartingTeam(world, 2, TeamDetails.withNewOrganization("Other", Nationality.FRA, "Other Group"));

            Exception e = assertThrows(IllegalStateException.class, () -> world.removeSeries(formula.getId()));
            assertEquals("Formula has a tier below it in its pyramid; remove that tier's series first", e.getMessage());

            world.removeSeries(feederA.getId());   // Feeder B still holds tier 2, so Junior keeps its ladder
            assertEquals(List.of("Formula", "Feeder B", "Junior"), world.allSeries().stream().map(Series::getName).toList());
            assertEquals(List.of(0L, 1L, 2L), world.allSeries().stream().map(Series::getId).toList());
            assertEquals(List.of("Big", "Other"), world.teams().stream().map(Team::getName).toList());
            assertEquals(1, world.team(1).getSeriesId());   // Other followed Feeder B to its new ID
            assertEquals(List.of("Big Group", "Other Group"), world.organizations().stream().map(Organization::getName).toList());
            assertEquals("FB", world.series(1).getAbbreviation());
            assertEquals(3, World.restore(world.toSave()).allSeries().size());
        }
        @Test void seriesAreFixedOnceDriversExist(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> w.world.removeSeries(w.formula.getId()));
        }
        @Test void teamsAreFixedOnceDriversExist(){
            TestWorld w = new TestWorld();
            Exception e = assertThrows(IllegalStateException.class, () -> w.world.removeStartingTeam(w.t(0)));
            assertEquals("The drivers are generated, so the teams are fixed until the first offseason", e.getMessage());
        }
        @Test void noStartingTeamsOnceDriversExist(){
            TestWorld w = new TestWorld();   // already has drivers
            Exception e = assertThrows(IllegalStateException.class, () -> new TeamGenerator(new RandomDiceRoller()).foundStartingTeam(w.world, w.formula.getId(),
                TeamDetails.withNewOrganization("Late", Nationality.GBR, "Late Group")));
            assertEquals("The drivers are generated, so the teams are fixed until the first offseason", e.getMessage());
        }
        @Test void detailsNeedAnOrganization(){
            assertThrows(IllegalArgumentException.class, () -> TeamDetails.withNewOrganization("Team", Nationality.GBR, " "));
        }
    }
}
