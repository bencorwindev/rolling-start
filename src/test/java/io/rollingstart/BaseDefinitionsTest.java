package io.rollingstart;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestClassOrder;

/**
 * Unit test for simple App.
 */
public class BaseDefinitionsTest { 
    @TestClassOrder(ClassOrderer.OrderAnnotation.class)
    @Nested @Order(1)
    class TrackAdjustmentsTest{
         @Test void validTrackAdjustments(){
            TrackAdjustments adjustments = new TrackAdjustments(0.3, -0.2);
            assertEquals(0.3, adjustments.getAdjustment(TrackType.OVAL));
        }
        @Test  void driftCase(){
            TrackAdjustments adjustments = new TrackAdjustments(0.1, 0.2);
            assertEquals(-0.3, adjustments.getAdjustment(TrackType.ROAD));
        }
        @Test void roundingUpCase(){
            assertThrows(IllegalArgumentException.class, () -> {
                new TrackAdjustments(0.15, 0.15);
            });
        }
        @Test void roundingDownCase(){
            TrackAdjustments adjustments = new TrackAdjustments(0.14, 0.2);
            assertEquals(0.1, adjustments.getAdjustment(TrackType.OVAL));
        }
        @Test void invalidOvalCase1(){
            assertThrows(IllegalArgumentException.class, () -> {
                new TrackAdjustments(0.4, 0.1);
            });
        }
        @Test void invalidOvalCase2(){
            assertThrows(IllegalArgumentException.class, () -> {
                new TrackAdjustments(-0.4, 0.1);
            });
        }
        @Test void invalidStreetCase1(){
            assertThrows(IllegalArgumentException.class, () -> {
                new TrackAdjustments(0.1, 0.4);
            });
        }
        @Test void invalidStreetCase2(){
            assertThrows(IllegalArgumentException.class, () -> {
                new TrackAdjustments(0.1, -0.4);
            });
        }
        @Test void invalidRoadCase1(){
            assertThrows(IllegalArgumentException.class, () -> {
                new TrackAdjustments(0.2, 0.2);
            });
        }
        @Test void invalidRoadCase2(){
            assertThrows(IllegalArgumentException.class, () -> {
                new TrackAdjustments(-0.2, -0.2);
            });
        }
        @Test void zeroCase(){
            TrackAdjustments adjustments = new TrackAdjustments(0.0, 0.0);
            assertEquals(0.0, adjustments.getAdjustment(TrackType.ROAD));
        }
        @Test void equalsCase(){
            TrackAdjustments adjustments1 = new TrackAdjustments(0.1, 0.2);
            TrackAdjustments adjustments2 = new TrackAdjustments(0.1, 0.2);
            assertEquals(adjustments1, adjustments2);
            assertEquals(adjustments1.hashCode(), adjustments2.hashCode());
        }
        @Test void validAdjustmentsDespiteFloatingPointDrift(){
            // 0.1 + 0.2 - 0.3 is not exactly 0.0 in doubles
            assertTrue(new TrackAdjustments(0.1, 0.2).validAdjustments());
        }
        @Test void allConstructedAdjustmentsAreValid(){
            for(int oval = -3; oval <= 3; oval++){
                for(int street = -3; street <= 3; street++){
                    if(Math.abs(oval + street) <= 3){
                        assertTrue(new TrackAdjustments(oval/10.0, street/10.0).validAdjustments(), oval + ", " + street);
                    }
                }
            }
        }
        @Test void allValidCases(){
            HashSet<TrackAdjustments> adjustmentsSet = new HashSet<>();
            for(int oval = -3; oval <= 3; oval += 1){
                for(int street = -3; street <= 3; street += 1){
                    if(Math.abs((oval + street)/10.0) <= 0.3 && Math.abs(oval/10.0) <= 0.3 && Math.abs(street/10.0) <= 0.3){
                        TrackAdjustments adjustments = new TrackAdjustments(oval/10.0, street/10.0);
                        adjustmentsSet.add(adjustments);
                    }
                }
            }
            assertEquals(37, adjustmentsSet.size());
        }
    }
    @Nested @Order(2)
    class DriverTest{
        @Test void invalidName(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Driver("", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            });
        }
        @Test void invalidNationality(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Driver("John Doe", 1, 1990, null, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            });
        }
        @Test void invalidYearOfBirth(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Driver("John Doe", 1, 2015, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            });
        }
        @Test void invalidRatingAbove(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 3.0, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            });
        }
        @Test void invalidRatingBelow(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 0.0, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            });
        }
        @Test void invalidAdjustments(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, null, false);
            });
        }
        @Test void upperRatingBoundRounded(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 2.504, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            assertEquals(2.5, driver.getRating());
        }
        @Test void lowerRatingBoundRounded(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 0.496, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            assertEquals(0.5, driver.getRating());
        }
        @Test void changeRatingAbove(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            driver.changeRating(3.0);
            assertEquals(2.5, driver.getRating());
        }
        @Test void changeRatingBelow(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            driver.changeRating(0.0);
            assertEquals(0.5, driver.getRating());
        }
        @Test void changeRatingAboveRounded(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            driver.changeRating(2.504);
            assertEquals(2.5, driver.getRating());
        }
        @Test void changeRatingBelowRounded(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            driver.changeRating(0.496);
            assertEquals(0.5, driver.getRating());
        }
        @Test void activeToFreeAgent(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            driver.changeStatus(DriverStatus.FREE_AGENT);
            assertEquals(DriverStatus.FREE_AGENT, driver.getStatus());
        }
        @Test void freeAgentToActive(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.FREE_AGENT, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            driver.changeStatus(DriverStatus.ACTIVE);
            assertEquals(DriverStatus.ACTIVE, driver.getStatus());
        }
        @Test void retiredDoesNothing(){    
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.RETIRED, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            driver.changeStatus(DriverStatus.ACTIVE);
            assertEquals(DriverStatus.RETIRED, driver.getStatus());
        }
        @Test void retireDriverSetsStatusAndRetirementYear(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            driver.retireDriver(2025);
            assertEquals(DriverStatus.RETIRED, driver.getStatus());
            assertEquals(2025, driver.getRetiredSeason());
        }
        @Test void ageAtThisTime(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            assertEquals(30, driver.ageAtThisTime(2020));
        }
        @Test void finalFieldGetters(){
            TrackAdjustments adjustments = new TrackAdjustments(0.1, -0.1);
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, adjustments, false);
            assertEquals(2010, driver.getDebutSeason());
            assertEquals(adjustments, driver.getTrackAdjustments());
        }
        @Test void correctEffectiveRatingsForAllTrackTypes(){
            Driver driver = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            // Test effective rating for each track type
            assertEquals(1.6, driver.effectiveRating(TrackType.OVAL));
            assertEquals(1.4, driver.effectiveRating(TrackType.STREET));
            assertEquals(1.5, driver.effectiveRating(TrackType.ROAD));
        }
        @Test void equalDriversDifferentNames(){
            Driver driver1 = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            Driver driver2 = new Driver("Jane Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            assertEquals(driver1, driver2);
            assertEquals(driver1.hashCode(), driver2.hashCode());
        }
        @Test void sameDriverDifferentIDs(){
            Driver driver1 = new Driver("John Doe", 1, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            Driver driver2 = new Driver("John Doe", 2, 1990, Nationality.USA, Gender.MALE, DriverStatus.ACTIVE, 1.5, 2010, 2020, new TrackAdjustments(0.1, -0.1), false);
            assertEquals(false, driver1.equals(driver2));
        }
    }
    @Nested @Order (3)
    class TeamTest{
        @Test void invalidName(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Team("", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            });
        }
        @Test void invalidNationality(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, null, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            });
        }
        @Test void invalidRatingAbove(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 3.0, new TrackAdjustments(0.1, -0.1));
            });
        }
        @Test void invalidRatingBelow(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 0.0, new TrackAdjustments(0.1, -0.1));
            });
        }
        @Test void invalidAdjustments(){
            assertThrows(IllegalArgumentException.class, () -> {
                new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, null);
            });
        }
        @Test void upperRatingBoundRounded(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 2.504, new TrackAdjustments(0.1, -0.1));
            assertEquals(2.5, team.getRating());
        }
        @Test void lowerRatingBoundRounded(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 0.496, new TrackAdjustments(0.1, -0.1));
            assertEquals(0.5, team.getRating());
        }
        @Test void changeRatingAbove(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            team.changeRating(3.0);
            assertEquals(2.5, team.getRating());
        }
        @Test void changeRatingBelow(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            team.changeRating(0.0);
            assertEquals(0.5, team.getRating());
        }
        @Test void changeRatingAboveRounded(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            team.changeRating(2.504);
            assertEquals(2.5, team.getRating());
        }
        @Test void changeRatingBelowRounded(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            team.changeRating(0.496);
            assertEquals(0.5, team.getRating());
        }
        @Test void foldToActiveDoesNothing(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.FOLDED, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            team.changeStatus(TeamStatus.ACTIVE);
            assertEquals(TeamStatus.FOLDED, team.getStatus());
        }
        @Test void actuallyFolds(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            team.foldTeam(2025);
            assertEquals(TeamStatus.FOLDED, team.getStatus());
            assertEquals(2025, team.getFoldedSeason());
        }
        @Test void invalidAdjustmentChange(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            assertThrows(IllegalArgumentException.class, () -> {
                team.changeTrackAdjustments(new TrackAdjustments(0.4, 0.1));
            });
        }
        @Test void validAdjustmentChange(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            team.changeTrackAdjustments(new TrackAdjustments(0.2, -0.1));
            assertEquals(0.2, team.getTrackAdjustments().getAdjustment(TrackType.OVAL));
        }
        @Test void finalFieldGetters(){
            Team team = new Team("Team A", 1, 7, 9, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            assertEquals(7, team.getSeriesId());
            assertEquals(9, team.getOrganizationId());
            assertEquals(2010, team.getFirstSeason());
        }
        @Test void correctEffectiveRatingsForAllTrackTypes(){
            Team team = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            // Test effective rating for each track type
            assertEquals(1.6, team.effectiveRating(TrackType.OVAL));
            assertEquals(1.4, team.effectiveRating(TrackType.STREET));
            assertEquals(1.5, team.effectiveRating(TrackType.ROAD));
        }
        @Test void equalTeamsDifferentNames(){
            Team team1 = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            Team team2 = new Team("Team B", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            assertEquals(team1, team2);
            assertEquals(team1.hashCode(), team2.hashCode());
        }
        @Test void sameTeamDifferentIDs(){
            Team team1 = new Team("Team A", 1, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            Team team2 = new Team("Team A", 2, 1, 1, TeamStatus.ACTIVE, Nationality.USA, 2010, 2020, 1.5, new TrackAdjustments(0.1, -0.1));
            assertEquals(false, team1.equals(team2));
        }
    }
}
