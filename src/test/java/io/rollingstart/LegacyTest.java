package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.Legacy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

// 2.0: owners' legacy scores, with the points worked out by hand
public class LegacyTest {
    private static void owners(TestWorld w){
        for(int i = 0; i < 3; i++){
            Owner o = w.world.owners().add("Owner " + i, TestWorld.YEAR - 50, Nationality.GBR, Gender.FEMALE, null, 0);
            w.world.owners().start(o.getId(), w.o(i), Ownership.Start.FIRST);
        }
    }
    private static Legacy.Score score(TestWorld w, int organization){
        return Legacy.all(w.world).get(w.world.owners().of(w.o(organization)).get(0).ownerId());
    }
    private static List<Legacy.Kind> kinds(Legacy.Score s){
        return s.entries().stream().map(Legacy.Entry::kind).toList();
    }

    @Test void titlesWinsAndPlaces(){
        TestWorld w = new TestWorld();
        owners(w);
        w.signFullGrid();
        w.start(2);
        w.runRound(0, 1, 2, 3, 4, 5);
        assertEquals(0, score(w, 0).points());   // only finished seasons
        assertEquals(0, score(w, 0).seasons());
        w.runRound(2, 0, 1, 3, 4, 5);
        w.world.closeSeason(new FixedDiceRoller());
        // Team 0 has 10+6+6+4 to team 1's 4+3+10+3; driver 0 has 16 to driver 2's 14
        assertEquals(10 + 8 + 2.5, score(w, 0).points(), 1e-9);
        assertEquals(2.5, score(w, 1).points(), 1e-9);
        assertEquals(0, score(w, 2).points());
        assertEquals(List.of(Legacy.Kind.TEAM_TITLE, Legacy.Kind.DRIVER_TITLE, Legacy.Kind.WINS), kinds(score(w, 0)));

        w.signFullGrid();
        w.start(1);
        w.runRound(4, 5, 2, 3, 0, 1);
        w.world.closeSeason(new FixedDiceRoller());
        Legacy.Score last = score(w, 2);   // the champions, up from third
        assertEquals(10 + 8 + 5 + 2, last.points(), 1e-9);
        assertEquals(12.5, last.average(), 1e-9);
        assertEquals(2, last.entries().get(3).count());
        assertEquals(20.5 / 2, score(w, 0).average(), 1e-9);   // falling costs nothing
        assertEquals(2.5, score(w, 1).points(), 1e-9);
        assertNull(last.rank());   // not after two seasons
    }

    @Test void lowerTiersCountHalf(){
        TestWorld w = new TestWorld();
        Series junior = w.addJunior();
        owners(w);
        w.signFullGrid();
        w.signJuniorGrid();
        w.start(1);
        w.runRound(Map.of(w.formula.getId(), new long[]{0, 1, 2, 3, 4, 5}, junior.getId(), new long[]{10, 11, 8, 9, 6, 7}));
        w.world.closeSeason(new FixedDiceRoller());
        assertEquals(23, score(w, 0).points(), 1e-9);
        assertEquals(11.5, score(w, 2).points(), 1e-9);
    }

    @Test void aCrewIsOneTitle(){
        TestWorld w = TestWorld.sharedCars();
        owners(w);
        w.signFullGrid();
        w.start(1);
        w.defaultLineups();
        new io.rollingstart.engine.RaceSimulator(new RandomDiceRoller(new java.util.Random(8))).runRace(w.world, w.formula.getId());
        w.world.closeSeason(new RandomDiceRoller(new java.util.Random(1)));
        List<Legacy.Entry> titles = Legacy.all(w.world).values().stream().flatMap(s -> s.entries().stream()).filter(e -> e.kind() == Legacy.Kind.DRIVER_TITLE).toList();
        assertEquals(1, titles.size());
        assertEquals(2, titles.get(0).driverIds().size());
        assertEquals(8, titles.get(0).points());
    }

    @Test void everyTeamCounts(){
        TestWorld w = TestWorld.sharedOrganization();
        for(int i = 0; i < 3; i += 2)
            w.world.owners().start(w.world.owners().add("Owner " + i, TestWorld.YEAR - 50, Nationality.GBR, Gender.MALE, null, 0).getId(), w.o(i), Ownership.Start.FIRST);
        w.signFullGrid();
        w.start(2);
        w.runRound(0, 1, 2, 3, 4, 5);
        w.runRound(2, 0, 1, 3, 4, 5);
        w.world.closeSeason(new FixedDiceRoller());
        assertEquals(10 + 8 + 2.5 + 2.5, score(w, 0).points(), 1e-9);
    }

    @Test void academyDriversReachingTheTop(){
        TestWorld w = new TestWorld();
        owners(w);
        Driver kid = w.world.addDriver("Kid", TestWorld.YEAR - 16, Nationality.GBR, Gender.FEMALE, 1.0, TestWorld.NEUTRAL, false);
        w.world.addAcademyContract(kid.getId(), w.o(0));
        w.signFullGrid();
        w.start(1);
        w.runRound(0, 1, 2, 3, 4, 5);
        w.world.closeSeason(new FixedDiceRoller());
        assertTrue(!kinds(score(w, 0)).contains(Legacy.Kind.ACADEMY));
        for(int i = 0; i < 5; i++)
            w.signRace(w.d(i), w.t(i / 2), 1);
        w.signRace(kid.getId(), w.t(2), 1);   // at another organization: still theirs
        w.start(1);
        w.runRound();
        assertTrue(!kinds(score(w, 0)).contains(Legacy.Kind.ACADEMY));
        w.world.closeSeason(new FixedDiceRoller());
        List<Legacy.Entry> graduates = Legacy.all(w.world).values().stream().flatMap(s -> s.entries().stream()).filter(e -> e.kind() == Legacy.Kind.ACADEMY).toList();
        assertEquals(1, graduates.size());
        assertEquals(w.o(0), graduates.get(0).organizationId());
        assertEquals(1, graduates.get(0).points());
        assertEquals(List.of(kid.getId()), graduates.get(0).driverIds());
    }

    @Test void testBuildSavesGetTheLowerAcademyPoints(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        LegacyRules before = new LegacyRules(10, 8, 5, 1, 3, 3, 0.5, 10, 0.9, 0.4, 0.06, 0.2, 0.2, 40, 18);
        java.nio.file.Path file = dir.resolve("old.rollingstart");
        JsonWorldStore store = new JsonWorldStore();
        store.save(new World(Rules.defaults().with(before), TestWorld.YEAR), file);
        assertEquals(LegacyRules.defaults(), store.load(file).getRules().legacy());
    }

    @Test void rulesAreChecked(){
        LegacyRules d = LegacyRules.defaults();
        assertEquals(1, d.tierWeight(1));
        assertEquals(0.25, d.tierWeight(3));
        assertThrows(IllegalArgumentException.class, () -> new LegacyRules(-1, 8, 5, 1, 3, 3, 0.5, 10, 0.9, 0.4, 0.06, 0.2, 0.2, 40, 18));
        assertThrows(IllegalArgumentException.class, () -> new LegacyRules(10, 8, 5, 1, 3, 3, 0.5, 10, 1.1, 0.4, 0.06, 0.2, 0.2, 40, 18));
        assertThrows(IllegalArgumentException.class, () -> new LegacyRules(10, 8, 5, 1, 3, 3, 0.5, 0, 0.9, 0.4, 0.06, 0.2, 0.2, 40, 18));
    }
}
