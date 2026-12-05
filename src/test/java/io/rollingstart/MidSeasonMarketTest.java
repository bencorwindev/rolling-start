package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.MidSeasonMarket;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.TeamGenerator.TeamDetails;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

public class MidSeasonMarketTest {
    private static final int SEASON = YEAR + 1;

    private static SeatContract contractOf(TestWorld w, int driver){
        return w.world.raceContractOf(w.d(driver), SEASON, w.world.completedRounds() + 1).get();
    }
    private static void drop(TestWorld w, int driver){
        w.world.terminateContract(contractOf(w, driver).getId(), ContractEndReason.DROPPED);
    }
    private static void injure(TestWorld w, long driverId){
        w.world.addAbsence(driverId, OptionalLong.empty(), SEASON, w.world.completedRounds() + 1, AbsenceReason.INJURY);
    }
    private static Driver young(TestWorld w, String name, double rating){
        Driver driver = w.world.addDriver(name, 2008, Nationality.GBR, Gender.MALE, rating, TestWorld.NEUTRAL, false);
        w.drivers.add(driver);
        return driver;
    }
    // Always rolls the same fraction; die rolls are 1
    private static DiceRoller always(double fraction){
        return new DiceRoller(){
            public int roll(int sides){ return 1; }
            public double fraction(){ return fraction; }
        };
    }
    @Test void theDropChanceScalesToTheCalendar(){
        MidSeasonRules rules = MidSeasonRules.defaults();
        assertEquals(0.05, rules.dropChancePerRace(20), 1e-12);   // the reference season
        assertEquals(1 - Math.pow(0.95, 20.0 / 41), rules.dropChancePerRace(41), 1e-12);   // about 2.5% in a 41-race season
        assertEquals(1 - Math.pow(0.95, 2), rules.dropChancePerRace(10), 1e-12);   // about 9.75% in a 10-race season
        double surviveLong = Math.pow(1 - rules.dropChancePerRace(41), 41), surviveRef = Math.pow(0.95, 20);
        assertEquals(surviveRef, surviveLong, 1e-12);   // the same risk over a whole season
        assertThrows(IllegalArgumentException.class, () -> rules.dropChancePerRace(0));
    }

    private static Rules dropChance(double chance){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(), d.universe(), d.career(), d.market(), d.economy(), d.academy(),
            new MidSeasonRules(chance, d.midSeason().noPipelineFactor(), d.midSeason().dropAfterShare(), d.midSeason().noDropFinalRounds()), d.carNumbers(), d.hallOfFame());
    }

    // Driver 1 finished last twice in season 2 (expected 2nd)
    @Nested class AtRisk {
        @Test void aRunBelowExpectation(){
            TestWorld w = TestWorld.strugglingDriverOne();
            assertTrue(w.world.atRiskOfDrop(contractOf(w, 1).getId()));
            assertFalse(w.world.atRiskOfDrop(contractOf(w, 0).getId()));
            assertFalse(w.world.atRiskOfDrop(contractOf(w, 5).getId()));   // expected 6th, finishing 5th
        }
        @Test void notBeforeAThirdOfTheRaces(){
            TestWorld w = TestWorld.secondSeason(x -> {}, x -> {}, 1, 0, 2, 3, 4, 5, 1);
            assertFalse(w.world.atRiskOfDrop(contractOf(w, 1).getId()));
        }
        @Test void notInTheFinalRounds(){
            TestWorld w = TestWorld.secondSeason(x -> {}, x -> {}, 4, 0, 2, 3, 4, 5, 1);
            assertFalse(w.world.atRiskOfDrop(contractOf(w, 1).getId()));
        }
        @Test void notInTheFirstSeasonAtTheTeam(){
            TestWorld w = new TestWorld();
            w.signFullGrid();
            w.start(6);
            w.runRound(0, 2, 3, 4, 5, 1);
            w.runRound(0, 2, 3, 4, 5, 1);
            assertFalse(w.world.atRiskOfDrop(w.world.raceContractOf(w.d(1), YEAR, 3).get().getId()));
        }
        @Test void oncePerTeamPerSeason(){
            TestWorld w = TestWorld.secondSeason(x -> {}, x -> {}, 2, 2, 3, 4, 5, 1, 0);   // both team 0 drivers at the back
            assertTrue(w.world.atRiskOfDrop(contractOf(w, 0).getId()));
            drop(w, 1);
            assertTrue(w.world.droppedThisSeason(w.t(0)));
            assertFalse(w.world.atRiskOfDrop(contractOf(w, 0).getId()));
            Exception e = assertThrows(IllegalArgumentException.class, () -> drop(w, 0));
            assertTrue(e.getMessage().startsWith("Driver 0 can't be dropped"));
        }
        @Test void onlyAtRiskDriversCanBeDropped(){
            TestWorld w = TestWorld.strugglingDriverOne();
            assertThrows(IllegalArgumentException.class, () -> drop(w, 0));
        }
    }

    @Nested class Replacements_ {
        @Test void reserveFirst(){
            TestWorld w = TestWorld.secondSeason(x -> x.drivers.add(x.world.addDriver("Reserve", 2000, Nationality.GBR, Gender.MALE, 0.9, TestWorld.NEUTRAL, false)),
                x -> x.signReserve(x.d(7), x.t(0)), 2, 0, 2, 3, 4, 5, 1);
            drop(w, 1);
            assertEquals(Optional.of(new Replacements(Replacements.Source.RESERVE, List.of(w.d(7)))), w.world.replacementCandidates(w.t(0)));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(6), w.t(0), 1));
            assertEquals("Team 0 must sign from its reserve options first: driver(s) [7]", e.getMessage());
            SeatContract race = w.signRace(w.d(7), w.t(0), 1);
            assertTrue(w.world.reserveContractOf(w.d(7), SEASON, race.getStartRound()).isEmpty());   // promoted: no longer the team's reserve
            assertTrue(w.world.contractsOfDriver(w.d(7)).stream().anyMatch(c -> c.getType() == ContractType.RESERVE
                && c.getEndReason().filter(r -> r == ContractEndReason.PROMOTED).isPresent()));
        }
        @Test void oldSavesEndASameTeamReserveDeal(){   // before 1.3 a promoted reserve kept the deal
            TestWorld w = TestWorld.secondSeason(x -> x.drivers.add(x.world.addDriver("Reserve", 2000, Nationality.GBR, Gender.MALE, 0.9, TestWorld.NEUTRAL, false)),
                x -> x.signReserve(x.d(7), x.t(0)), 2, 0, 2, 3, 4, 5, 1);
            drop(w, 1);
            SeatContract race = w.signRace(w.d(7), w.t(0), 1);
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(new com.google.gson.Gson().toJson(w.world.toSave())).getAsJsonObject();
            for(com.google.gson.JsonElement c : root.getAsJsonArray("seatContracts"))
                if(c.getAsJsonObject().get("driverId").getAsLong() == w.d(7) && c.getAsJsonObject().get("type").getAsString().equals("RESERVE"))
                    c.getAsJsonObject().remove("endReason");   // the deal as an old save kept it
            World loaded = World.restore(new com.google.gson.Gson().fromJson(root, WorldSave.class));
            assertTrue(loaded.reserveContractOf(w.d(7), SEASON, race.getStartRound()).isEmpty());
            assertTrue(loaded.reserveContractOf(w.d(7), SEASON, race.getStartRound() - 1).isPresent());   // a reserve until the promotion
        }
        @Test void bestAcademyDriverBeforeFreeAgents(){
            TestWorld w = TestWorld.secondSeason(x -> {
                x.world.addAcademyContract(young(x, "Prospect", 0.9).getId(), x.o(0));
                x.world.addAcademyContract(young(x, "Better", 1.1).getId(), x.o(0));
            }, x -> {}, 2, 0, 2, 3, 4, 5, 1);
            drop(w, 1);
            assertEquals(Optional.of(new Replacements(Replacements.Source.ACADEMY, List.of(w.d(8)))), w.world.replacementCandidates(w.t(0)));
            assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(7), w.t(0), 1));
        }
        @Test void freeAgentsNotTheDroppedDriver(){
            TestWorld w = TestWorld.strugglingDriverOne();
            drop(w, 1);
            assertEquals(Optional.of(new Replacements(Replacements.Source.FREE_AGENT, List.of(w.d(6)))), w.world.replacementCandidates(w.t(0)));
            assertThrows(IllegalArgumentException.class, () -> w.signRace(w.d(1), w.t(0), 1));
        }
        @Test void injuredFreeAgentsAreSkipped(){
            TestWorld w = TestWorld.strugglingDriverOne();
            drop(w, 1);
            injure(w, w.d(6));
            assertEquals(Optional.empty(), w.world.replacementCandidates(w.t(0)));   // no lower tier either: the seat stays empty
            new MidSeasonMarket(new RandomDiceRoller(new Random(1))).fillSeats(w.world, w.t(0));
            assertEquals(1, w.world.openRaceSeats(w.t(0)));
        }
        @Test void reservesSignBetweenSeasons(){
            TestWorld w = TestWorld.strugglingDriverOne();
            assertThrows(IllegalArgumentException.class, () -> w.world.addSeatContract(w.d(6), w.t(0), ContractType.RESERVE, SEASON,
                TestWorld.salaries(1, TestWorld.MIN_RESERVE_SALARY), false, false, Optional.empty()));
        }
        @Test void promotionsCantBeEndedByHand(){
            TestWorld w = TestWorld.strugglingDriverOne();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.terminateContract(contractOf(w, 1).getId(), ContractEndReason.PROMOTED));
            assertEquals("A mid-season promotion happens automatically when a higher-tier team signs the driver", e.getMessage());
        }
    }

    // A junior series (teams 3-5, drivers 7-12, spare driver 13) under the formula. The
    // season-1 junior champion is barred there, so the spare takes their seat; Sub and the
    // champion are injured, so there are no free agents for the formula
    @Nested class Promotions {
        private long champion;

        private TestWorld withJuniors(){
            TestWorld w = TestWorld.secondSeason(x -> {
                x.addJunior();
                x.drivers.add(x.world.addDriver("Spare", 2000, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
                for(int i = 0; i < 6; i++)
                    x.signRace(x.d(7 + i), x.t(3 + i / 2), 1);
            }, x -> {
                champion = x.world.season(YEAR).finalStandings(x.teams.get(3).getSeriesId()).get().drivers().get(0).id();
                for(int i = 0; i < 6; i++)
                    x.signRace(x.d(7 + i) == champion ? x.d(13) : x.d(7 + i), x.t(3 + i / 2), 1);
            }, 2, 0, 2, 3, 4, 5, 1);
            drop(w, 1);
            injure(w, w.d(6));
            injure(w, champion);
            return w;
        }
        @Test void fromOneTierLowerWhenNoFreeAgentIsAvailable(){
            TestWorld w = withJuniors();
            Replacements candidates = w.world.replacementCandidates(w.t(0)).get();
            assertEquals(Replacements.Source.LOWER_TIER, candidates.source());
            assertEquals(6, candidates.drivers().size());
            for(long driverId : candidates.drivers())
                assertEquals(2, w.world.series(w.world.team(w.world.raceContractOf(driverId, SEASON, 3).get().getTeamId()).getSeriesId()).getTier());
        }
        @Test void thePromotedDriversOldSeatIsFilledToo(){
            TestWorld w = withJuniors();
            int promoted = w.d(9) == champion ? 10 : 9;
            SeatContract old = contractOf(w, promoted);
            long juniorTeam = old.getTeamId();
            w.signRace(w.d(promoted), w.t(0), 1);
            assertEquals(ContractEndReason.PROMOTED, old.getEndReason().get());
            assertEquals(2, old.getTerminatedLastRound());
            assertEquals(1, w.world.openRaceSeats(juniorTeam));
            // The only free agent is the dropped Formula driver, who can't drop down to Junior (1.2): nobody is available
            assertEquals(Optional.empty(), w.world.replacementCandidates(juniorTeam));
            assertFalse(w.world.mayRaceIn(w.d(1), w.world.team(juniorTeam).getSeriesId()));
        }
        @Test void theEngineFollowsTheChain(){
            TestWorld w = withJuniors();
            List<SeatContract> signed = new MidSeasonMarket(new RandomDiceRoller(new Random(2))).fillSeats(w.world, w.t(0));
            assertEquals(1, signed.size());   // the promotion; the junior seat it opens stays empty, as the dropped Formula driver can't drop down
            assertEquals(0, w.world.openRaceSeats(w.t(0)));
            assertEquals(1, w.world.teams().stream().mapToInt(t -> w.world.openRaceSeats(t.getId())).sum());
        }
    }

    @Nested class Engine {
        @Test void dropsAndReplacesBeforeTheRound(){
            TestWorld w = TestWorld.strugglingDriverOne();
            List<SeatContract> signed = new MidSeasonMarket(always(0.01)).dropsAndReplacements(w.world);
            assertEquals(ContractEndReason.DROPPED, w.world.raceContractOf(w.d(1), SEASON, 2).get().getEndReason().get());
            assertEquals(1, signed.size());
            SeatContract replacement = signed.get(0);
            assertEquals(w.d(6), replacement.getDriverId());
            assertEquals(w.t(0), replacement.getTeamId());
            assertEquals(3, replacement.getStartRound());
            assertTrue(replacement.salaryFor(SEASON) >= TestWorld.MIN_SALARY);
        }
        @Test void aFailedRollKeepsTheDriver(){
            TestWorld w = TestWorld.strugglingDriverOne();
            assertEquals(List.of(), new MidSeasonMarket(always(0.16)).dropsAndReplacements(w.world));   // over the chance (see below)
            assertFalse(contractOf(w, 1).isTerminated());
        }
        // A 6-race season: 1 - 0.95^(20/6), about 15.7%, with a reserve or academy driver ready, half
        // that (7.9%) without: a roll of 0.10 drops only with a pipeline
        @Test void noPipelineHalvesTheChance(){
            TestWorld without = TestWorld.strugglingDriverOne();
            assertEquals(List.of(), new MidSeasonMarket(always(0.10)).dropsAndReplacements(without.world));
            TestWorld with = TestWorld.secondSeason(x -> x.drivers.add(x.world.addDriver("Reserve", 2000, Nationality.GBR, Gender.MALE, 0.9, TestWorld.NEUTRAL, false)),
                x -> x.signReserve(x.d(7), x.t(0)), 2, 0, 2, 3, 4, 5, 1);
            List<SeatContract> signed = new MidSeasonMarket(always(0.10)).dropsAndReplacements(with.world);
            assertEquals(with.d(7), signed.get(0).getDriverId());
        }
        @Test void onlyDuringASeason(){
            TestWorld w = new TestWorld();
            assertThrows(IllegalStateException.class, () -> new MidSeasonMarket(new RandomDiceRoller()).dropsAndReplacements(w.world));
        }
    }

    // Every at-risk driver is dropped: seasons still run, seats are filled where anyone is available
    @Nested class WholeCareer {
        @Test void manyDropsOverFiveSeasons(){
            for(long seed = 0; seed < 3; seed++){
                TestWorld w = new TestWorld(dropChance(1.0));
                w.addJunior();
                RandomDiceRoller dice = new RandomDiceRoller(new Random(seed));
                OffseasonRunner runner = new OffseasonRunner(dice, TestWorld.NAMES);
                w.signFullGrid();
                w.signJuniorGrid();
                w.start(9);
                for(int year = 0; year < 5; year++){
                    new SeasonRunner(dice).finishSeason(w.world);
                    runner.advance(w.world);
                    if(runner.finishAdditions(w.world) == OffseasonRunner.Pause.NEW_TEAMS){
                        for(PlannedTeam planned : w.world.pendingNewTeams())
                            runner.nameTeam(w.world, planned, TeamDetails.withNewOrganization("New " + w.world.teams().size(), Nationality.GBR, "Owner " + w.world.organizations().size()));
                        runner.advance(w.world);
                    }
                    runner.confirmCalendars(w.world, OffseasonRunner.suggestedCalendars(w.world));
                }
                long drops = w.world.seatContracts().stream().filter(c -> c.getEndReason().filter(r -> r == ContractEndReason.DROPPED).isPresent()).count();
                assertTrue(drops > 0, "seed " + seed + " had no drops");
            }
        }
    }
}
