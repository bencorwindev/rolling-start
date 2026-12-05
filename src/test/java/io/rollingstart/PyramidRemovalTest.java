package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.Gson;
import java.util.Random;
import org.junit.jupiter.api.Test;

// 1.3: a pyramid with no series can be removed; the 1.0 pyramid goes last
public class PyramidRemovalTest {
    @Test void anEmptyPyramidCanBeRemoved(){
        TestWorld w = new TestWorld();
        Pyramid sports = w.world.addPyramid("Sports", 0.7);
        Pyramid touring = w.world.addPyramid("Touring", 0.5);
        w.world.removePyramid(sports.getID());
        assertFalse(w.world.pyramids().stream().anyMatch(p -> p.getID() == sports.getID()));
        World loaded = World.restore(new Gson().fromJson(new Gson().toJson(w.world.toSave()), WorldSave.class));   // a gap in the IDs loads
        assertEquals("Touring", loaded.pyramid(touring.getID()).getName());
        assertEquals(touring.getID() + 1, loaded.addPyramid("Rally", 0.4).getID());
    }
    @Test void notWithSeriesAndTheTopPyramidLast(){
        TestWorld w = new TestWorld();
        Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.removePyramid(w.pyramid.getID()));
        assertEquals("World still has series; remove them first", e.getMessage());
        World bare = new World(Rules.defaults(), TestWorld.YEAR);
        Pyramid top = bare.addPyramid("Top", 1.0);
        Pyramid sports = bare.addPyramid("Sports", 0.7);
        e = assertThrows(IllegalArgumentException.class, () -> bare.removePyramid(top.getID()));
        assertEquals("Top is the top pyramid (prestige 1.0), so it goes last", e.getMessage());
        bare.removePyramid(sports.getID());
        bare.removePyramid(top.getID());   // the only one left
        assertEquals(0, bare.pyramids().size());
    }
    @Test void notMidSeason(){
        TestWorld w = new TestWorld();
        Pyramid sports = w.world.addPyramid("Sports", 0.7);
        w.signFullGrid();
        w.start(1);
        assertThrows(IllegalStateException.class, () -> w.world.removePyramid(sports.getID()));
        w.runRound();
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        w.toStep(4);
        w.world.removePyramid(sports.getID());   // at the additions pause
        assertEquals(1, w.world.pyramids().size());
    }
}
