package io.rollingstart;

import static io.rollingstart.TestWorld.YEAR;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.AcademyEngine;
import io.rollingstart.engine.MidSeasonEngine;
import io.rollingstart.engine.MidSeasonEngine.AbsenceEnd;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

// 1.1: injuries follow each series' calendar, and only organizations with a tier-1 team run academies
public class CalendarAwareRulesTest {
    // Formula races four times, Junior twice (rounds 1 and 2), so Junior has rounds 3 and 4 off
    private static TestWorld shortJuniorCalendar(Rules rules){
        TestWorld w = new TestWorld(rules);
        Series junior = w.addJunior();
        w.signFullGrid();
        w.signJuniorGrid();
        w.startWith(Map.of(w.formula.getId(), List.of(w.road.getId(), w.road.getId(), w.road.getId(), w.road.getId()),
            junior.getId(), List.of(w.road.getId(), w.road.getId())));
        return w;
    }
    private static Rules injuries(double chance){
        Rules d = Rules.defaults();
        return new Rules(d.race(), d.timing(), new InjuryRules(chance, 0, 0, 0), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(),
            d.universe(), d.career(), d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame());
    }

    @Nested class Injuries {
        @Test void onlyDriversWhoseSeriesRacesThatRound(){
            TestWorld w = shortJuniorCalendar(injuries(0));
            w.runRound();
            w.runRound();
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAbsence(w.d(6), OptionalLong.of(w.t(3)), YEAR, 3, AbsenceReason.INJURY));
            assertEquals("Driver 6's series doesn't race in round 3, so nobody there can be injured or ill", e.getMessage());
            assertDoesNotThrow(() -> w.world.addAbsence(w.d(0), OptionalLong.of(w.t(0)), YEAR, 3, AbsenceReason.INJURY));
        }
        @Test void theEngineRollsOnlyForRacingSeries(){
            TestWorld w = shortJuniorCalendar(injuries(1.0));   // everyone who rolls is hurt
            w.runRound();
            w.runRound();
            new MidSeasonEngine(new RandomDiceRoller(new Random(1))).prepareRound(w.world);
            for(int i = 6; i < 12; i++)
                assertTrue(w.world.absenceCovering(w.d(i), YEAR, 3).isEmpty(), "junior driver " + i);
            assertTrue(w.world.absenceCovering(w.d(0), YEAR, 3).isPresent());
        }
        // Junior's two races are rounds 1 and 2 of four
        @Test void lengthCountsTheSeriesOwnRaces(){
            TestWorld w = shortJuniorCalendar(injuries(0));
            Season season = w.world.currentSeason().get();
            long junior = w.world.team(w.t(3)).getSeriesId();
            assertEquals(new AbsenceEnd(YEAR, 2), MidSeasonEngine.absenceEnd(season, 1, Optional.of(junior), 2));
            assertEquals(new AbsenceEnd(YEAR + 1, 1), MidSeasonEngine.absenceEnd(season, 1, Optional.of(junior), 3));   // the third race is next season's
            assertEquals(new AbsenceEnd(YEAR, 3), MidSeasonEngine.absenceEnd(season, 1, Optional.of(w.formula.getId()), 3));
            assertEquals(new AbsenceEnd(YEAR, 3), MidSeasonEngine.absenceEnd(season, 1, Optional.empty(), 3));          // a free agent counts rounds
            assertThrows(IllegalArgumentException.class, () -> MidSeasonEngine.absenceEnd(season, 1, Optional.empty(), 0));
        }
    }

    @Nested class Academies {
        @Test void onlyOrganizationsWithATierOneTeamRecruit(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            Organization small = w.world.addOrganization("Small", ManagementStyle.RECKLESS, 10_000_000);
            w.world.addStartingTeam("Junior 3", junior.getId(), small.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            Driver prospect = w.world.addDriver("Prospect", 2009, Nationality.GBR, Gender.FEMALE, 1.0, TestWorld.NEUTRAL, false);
            assertFalse(w.world.runsAcademy(small.getId()));
            assertTrue(w.world.runsAcademy(w.o(0)));
            Exception e = assertThrows(IllegalArgumentException.class, () -> w.world.addAcademyContract(prospect.getId(), small.getId()));
            assertEquals("Small has no tier-1 team, so it doesn't recruit academy drivers (they could never graduate)", e.getMessage());
        }
        @Test void theEngineSkipsThem(){
            TestWorld w = new TestWorld();
            Series junior = w.addJunior();
            Organization small = w.world.addOrganization("Small", ManagementStyle.RECKLESS, 10_000_000);
            w.world.addStartingTeam("Junior 3", junior.getId(), small.getId(), Nationality.GBR, 1.0, TestWorld.NEUTRAL);
            w.drivers.add(w.world.addDriver("Spare", 2004, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false));
            w.signFullGrid();
            w.signJuniorGrid();
            w.signRace(w.d(12), w.world.activeTeamsIn(junior.getId()).get(3).getId(), 1);
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.toStep(9);
            new AcademyEngine(new RandomDiceRoller(new Random(2))).recruit(w.world);
            assertEquals(0, w.world.academyMembers(small.getId(), YEAR + 1).size());
        }
        // Organization 0 cuts its tier-1 team but keeps its junior team: its academy member stays
        @Test void membersStayWhenTheTierOneTeamGoes(){
            TestWorld w = new TestWorld();
            w.addJunior();
            Driver member = w.world.addDriver("Member", 2009, Nationality.GBR, Gender.MALE, 1.0, TestWorld.NEUTRAL, false);
            w.world.addAcademyContract(member.getId(), w.o(0));
            w.signFullGrid();
            w.signJuniorGrid();
            w.start(1);
            w.runRound();
            w.world.closeSeason(new RandomDiceRoller(new Random(1)));
            w.fold(w.t(0));
            assertTrue(w.world.organization(w.o(0)).isActive());
            assertFalse(w.world.runsAcademy(w.o(0)));
            assertTrue(w.world.academyOf(member.getId(), YEAR + 1).isPresent());
        }
    }
}
