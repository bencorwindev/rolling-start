package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.RookieGenerator;
import java.util.Random;
import org.junit.jupiter.api.Test;

// 1.3: the user can add their own drivers in setup and at the offseason's additions (step 4) and
// calendars (step 5) pauses. Ability is rolled as for a generated driver of that age.
public class AddDriverTest {
    private static RookieGenerator generator(long seed){
        return new RookieGenerator(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES);
    }

    private static TestWorld afterASeason(){
        TestWorld w = new TestWorld();
        w.signFullGrid();
        w.start(2);
        w.runRound();
        w.runRound();
        w.world.closeSeason(new RandomDiceRoller(new Random(1)));
        return w;
    }

    @Test void aFreeAgentWithWhatTheUserChose(){
        TestWorld w = new TestWorld();
        Driver d = generator(1).custom(w.world, "  Ana Souza ", Nationality.BRA, Gender.FEMALE, 15);
        assertEquals("Ana Souza", d.getName());
        assertEquals(Nationality.BRA, d.getNationality());
        assertEquals(Gender.FEMALE, d.getGender());
        assertEquals(YEAR - 15, d.getYearOfBirth());
        assertEquals(DriverStatus.FREE_AGENT, d.getStatus());
        assertTrue(d.getRating() >= 0.5 && d.getRating() <= 2.5);
    }

    @Test void anOlderDriverHasTheExpectedExperience(){
        double young = generator(7).custom(new TestWorld().world, "A", Nationality.GBR, Gender.MALE, 15).getRating();
        double older = generator(7).custom(new TestWorld().world, "A", Nationality.GBR, Gender.MALE, 24).getRating();   // the same rolls
        assertTrue(older > young, older + " should be above " + young);
    }

    @Test void atTheAdditionsAndCalendarsPausesOnly(){
        TestWorld w = afterASeason();
        w.toStep(3);
        assertThrows(IllegalStateException.class, () -> generator(1).custom(w.world, "Early", Nationality.GBR, Gender.MALE, 16));
        w.toStep(4);
        generator(1).custom(w.world, "At four", Nationality.GBR, Gender.MALE, 16);
        w.toStep(5);
        generator(1).custom(w.world, "At five", Nationality.GBR, Gender.MALE, 16);
        w.toStep(6);
        assertThrows(IllegalStateException.class, () -> generator(1).custom(w.world, "Late", Nationality.GBR, Gender.MALE, 16));
        TestWorld running = new TestWorld();
        running.signFullGrid();
        running.start(2);
        assertThrows(IllegalStateException.class, () -> generator(1).custom(running.world, "Mid", Nationality.GBR, Gender.MALE, 16));
    }

    @Test void theyReplaceRookiesWhenTheGridsNeedDrivers(){
        TestWorld w = afterASeason();
        w.toStep(5);
        int before = RookieGenerator.rookiesNeeded(w.world);
        generator(1).custom(w.world, "Mine", Nationality.GBR, Gender.MALE, 16);
        assertEquals(Math.max(w.world.getRules().career().minRookies(), before - 1), RookieGenerator.rookiesNeeded(w.world));
    }

    @Test void aNameAndASensibleAge(){
        TestWorld w = new TestWorld();
        assertThrows(IllegalArgumentException.class, () -> generator(1).custom(w.world, " ", Nationality.GBR, Gender.MALE, 16));
        assertThrows(IllegalArgumentException.class, () -> generator(1).custom(w.world, "Too young", Nationality.GBR, Gender.MALE, 13));
        assertThrows(IllegalArgumentException.class, () -> generator(1).custom(w.world, "Too old", Nationality.GBR, Gender.MALE, 51));
    }
}
