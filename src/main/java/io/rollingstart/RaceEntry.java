package io.rollingstart;

import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;

// One driver's stored result in one race. Everything is a fact recorded when
// the race ran: ratings at the time, every roll, the final scores and the points
// awarded. Nothing is recalculated later, so historical results never change.
//
// DNQ entries have qualifying data only: no grid position, race roll, grid bonus,
// race score or laps. Race times are cosmetic but stored (they include random
// noise and there is no world seed); only finishers have one. DNQ and DSQ entries have no race position.
// The die size and which roll produces which status are Rules' business; the
// race validator checks them.
//
// In a race with stages, every entry that started has one stage roll and one stage
// position per stage before the finish (position 0, roll 0: not running at that
// stage's end); stagePoints is what those positions earned, and points includes it.
//
// Shared cars: car is the 1-based car within the team (0 when every driver has a car of
// their own). Every crew member has an entry with the car's rolls, grid, scores, laps,
// time, status, position and points, and their own ratings.
public record RaceEntry(
        long driverId,
        long teamId,
        double driverRating,
        double driverTrackAdjustment,
        double teamRating,
        double teamTrackAdjustment,
        int qualifyingRoll,
        double qualifyingScore,
        OptionalInt gridPosition,
        OptionalInt raceRoll,
        OptionalDouble gridBonusPercent,   // bonus applied for grid position; 0 for the last starter
        OptionalDouble raceScore,          // final score, after the grid bonus
        OptionalInt lapsCompleted,         // 0 for DNS; fewer than the race distance for lapped finishers and DNFs
        OptionalLong raceTimeMillis,       // finishers only: total time to take the flag
        FinishStatus status,
        OptionalInt position,
        int points,
        boolean pole,
        boolean fastestLap,
        java.util.List<Integer> stageRolls,
        java.util.List<Integer> stagePositions,
        int stagePoints,
        int car,
        java.util.List<Stint> stints,           // 2.0: in races with pit stops, else empty
        java.util.List<Integer> restartRolls,   // 2.0: one for each restart, for a car that ran the whole race
        OptionalInt lapsLed) {                  // 2.1: laps led, in a race whose scoring counts them, else empty

    // An entry in a race that doesn't count laps led
    public RaceEntry(long driverId, long teamId, double driverRating, double driverTrackAdjustment, double teamRating, double teamTrackAdjustment,
                     int qualifyingRoll, double qualifyingScore, OptionalInt gridPosition, OptionalInt raceRoll, OptionalDouble gridBonusPercent,
                     OptionalDouble raceScore, OptionalInt lapsCompleted, OptionalLong raceTimeMillis, FinishStatus status, OptionalInt position,
                     int points, boolean pole, boolean fastestLap, java.util.List<Integer> stageRolls, java.util.List<Integer> stagePositions, int stagePoints, int car, java.util.List<Stint> stints,
                     java.util.List<Integer> restartRolls){
        this(driverId, teamId, driverRating, driverTrackAdjustment, teamRating, teamTrackAdjustment, qualifyingRoll, qualifyingScore, gridPosition,
            raceRoll, gridBonusPercent, raceScore, lapsCompleted, raceTimeMillis, status, position, points, pole, fastestLap, stageRolls, stagePositions, stagePoints, car, stints, restartRolls, OptionalInt.empty());
    }

    // The same entry with its laps led and points
    public RaceEntry withLapsLed(OptionalInt led, int newPoints){
        return new RaceEntry(driverId, teamId, driverRating, driverTrackAdjustment, teamRating, teamTrackAdjustment, qualifyingRoll, qualifyingScore, gridPosition,
            raceRoll, gridBonusPercent, raceScore, lapsCompleted, raceTimeMillis, status, position, newPoints, pole, fastestLap, stageRolls, stagePositions, stagePoints, car, stints, restartRolls, led);
    }

    // An entry in a race without restarts
    public RaceEntry(long driverId, long teamId, double driverRating, double driverTrackAdjustment, double teamRating, double teamTrackAdjustment,
                     int qualifyingRoll, double qualifyingScore, OptionalInt gridPosition, OptionalInt raceRoll, OptionalDouble gridBonusPercent,
                     OptionalDouble raceScore, OptionalInt lapsCompleted, OptionalLong raceTimeMillis, FinishStatus status, OptionalInt position,
                     int points, boolean pole, boolean fastestLap, java.util.List<Integer> stageRolls, java.util.List<Integer> stagePositions, int stagePoints, int car, java.util.List<Stint> stints){
        this(driverId, teamId, driverRating, driverTrackAdjustment, teamRating, teamTrackAdjustment, qualifyingRoll, qualifyingScore, gridPosition,
            raceRoll, gridBonusPercent, raceScore, lapsCompleted, raceTimeMillis, status, position, points, pole, fastestLap, stageRolls, stagePositions, stagePoints, car, stints, java.util.List.of());
    }

    // An entry in a race without pit stops
    public RaceEntry(long driverId, long teamId, double driverRating, double driverTrackAdjustment, double teamRating, double teamTrackAdjustment,
                     int qualifyingRoll, double qualifyingScore, OptionalInt gridPosition, OptionalInt raceRoll, OptionalDouble gridBonusPercent,
                     OptionalDouble raceScore, OptionalInt lapsCompleted, OptionalLong raceTimeMillis, FinishStatus status, OptionalInt position,
                     int points, boolean pole, boolean fastestLap, java.util.List<Integer> stageRolls, java.util.List<Integer> stagePositions, int stagePoints, int car){
        this(driverId, teamId, driverRating, driverTrackAdjustment, teamRating, teamTrackAdjustment, qualifyingRoll, qualifyingScore, gridPosition,
            raceRoll, gridBonusPercent, raceScore, lapsCompleted, raceTimeMillis, status, position, points, pole, fastestLap, stageRolls, stagePositions, stagePoints, car, java.util.List.of());
    }

    // An entry in a car of one's own
    public RaceEntry(long driverId, long teamId, double driverRating, double driverTrackAdjustment, double teamRating, double teamTrackAdjustment,
                     int qualifyingRoll, double qualifyingScore, OptionalInt gridPosition, OptionalInt raceRoll, OptionalDouble gridBonusPercent,
                     OptionalDouble raceScore, OptionalInt lapsCompleted, OptionalLong raceTimeMillis, FinishStatus status, OptionalInt position,
                     int points, boolean pole, boolean fastestLap, java.util.List<Integer> stageRolls, java.util.List<Integer> stagePositions, int stagePoints){
        this(driverId, teamId, driverRating, driverTrackAdjustment, teamRating, teamTrackAdjustment, qualifyingRoll, qualifyingScore, gridPosition,
            raceRoll, gridBonusPercent, raceScore, lapsCompleted, raceTimeMillis, status, position, points, pole, fastestLap, stageRolls, stagePositions, stagePoints, 0);
    }

    // An entry in a race without stages
    public RaceEntry(long driverId, long teamId, double driverRating, double driverTrackAdjustment, double teamRating, double teamTrackAdjustment,
                     int qualifyingRoll, double qualifyingScore, OptionalInt gridPosition, OptionalInt raceRoll, OptionalDouble gridBonusPercent,
                     OptionalDouble raceScore, OptionalInt lapsCompleted, OptionalLong raceTimeMillis, FinishStatus status, OptionalInt position,
                     int points, boolean pole, boolean fastestLap){
        this(driverId, teamId, driverRating, driverTrackAdjustment, teamRating, teamTrackAdjustment, qualifyingRoll, qualifyingScore, gridPosition,
            raceRoll, gridBonusPercent, raceScore, lapsCompleted, raceTimeMillis, status, position, points, pole, fastestLap, java.util.List.of(), java.util.List.of(), 0, 0);
    }

    public RaceEntry {
        if(driverRating < 0.5 || driverRating > 2.5 || teamRating < 0.5 || teamRating > 2.5)
            throw new IllegalArgumentException("Ratings must be between 0.5 and 2.5, inclusive");
        if(Math.abs(driverTrackAdjustment) > 0.3 || Math.abs(teamTrackAdjustment) > 0.3)
            throw new IllegalArgumentException("Track adjustments must be within 0.3 of zero");
        if(status == null)
            throw new IllegalArgumentException("Finish status must not be null");
        if(gridPosition == null || raceRoll == null || gridBonusPercent == null || raceScore == null || lapsCompleted == null || raceTimeMillis == null || position == null)
            throw new IllegalArgumentException("Optional fields must not be null; use empty() for none");
        checkRoll(qualifyingRoll, "Qualifying roll");
        if(qualifyingScore < 0)
            throw new IllegalArgumentException("Qualifying score must not be negative");

        boolean raced = status != FinishStatus.DNQ;
        if(raced != gridPosition.isPresent() || raced != raceRoll.isPresent() || raced != gridBonusPercent.isPresent() || raced != raceScore.isPresent() || raced != lapsCompleted.isPresent())
            throw new IllegalArgumentException("Grid position, race roll, grid bonus, race score and laps are required, except for DNQ, which has none");
        if(raced){
            if(gridPosition.getAsInt() < 1)
                throw new IllegalArgumentException("Grid position must be at least 1");
            checkRoll(raceRoll.getAsInt(), "Race roll");
            if(gridBonusPercent.getAsDouble() < 0)
                throw new IllegalArgumentException("Grid bonus must not be negative");
            if(raceScore.getAsDouble() < 0)
                throw new IllegalArgumentException("Race score must not be negative");
            if(lapsCompleted.getAsInt() < 0)
                throw new IllegalArgumentException("Laps completed must not be negative");
            if(status == FinishStatus.DNS && lapsCompleted.getAsInt() != 0)
                throw new IllegalArgumentException("A driver who did not start completes no laps");
            if(status == FinishStatus.FINISHED && lapsCompleted.getAsInt() < 1)
                throw new IllegalArgumentException("A finisher must complete at least one lap");
        }

        boolean finished = status == FinishStatus.FINISHED;
        if(finished != raceTimeMillis.isPresent())
            throw new IllegalArgumentException("Race time is required for finishers and not allowed for anyone else");
        if(finished && raceTimeMillis.getAsLong() < 1)
            throw new IllegalArgumentException("Race time must be positive");

        if(status.hasRacePosition() != position.isPresent())
            throw new IllegalArgumentException(status.getDisplayName() + (status.hasRacePosition() ? " needs a race position" : " cannot have a race position"));
        if(position.isPresent() && position.getAsInt() < 1)
            throw new IllegalArgumentException("Position must be at least 1");

        // Pole is a qualifying result: the fastest qualifier starts first and keeps
        // the pole bonus whatever happens in the race.
        boolean onPole = gridPosition.isPresent() && gridPosition.getAsInt() == 1;
        if(pole != onPole)
            throw new IllegalArgumentException("Pole belongs exactly to the driver starting first on the grid");

        if(stageRolls == null || stagePositions == null)
            throw new IllegalArgumentException("Stage rolls and positions must not be null");
        try{
            stageRolls = java.util.List.copyOf(stageRolls);
            stagePositions = java.util.List.copyOf(stagePositions);
        }
        catch(NullPointerException e){
            throw new IllegalArgumentException("Stage rolls and positions must not contain null values");
        }
        if(stageRolls.size() != stagePositions.size())
            throw new IllegalArgumentException("Each stage needs a roll and a position");
        if(!raced && !stageRolls.isEmpty())
            throw new IllegalArgumentException("A DNQ has no stage results");
        for(int i = 0; i < stageRolls.size(); i++){
            if(stageRolls.get(i) < 0 || stagePositions.get(i) < 0)
                throw new IllegalArgumentException("Stage rolls and positions must not be negative");
            if((stageRolls.get(i) == 0) != (stagePositions.get(i) == 0))
                throw new IllegalArgumentException("A stage roll and position go together: both 0 when not running");
        }
        if(stints == null || stints.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("Stints must not be null");
        stints = java.util.List.copyOf(stints);
        if(!stints.isEmpty()){
            if(status == FinishStatus.DNQ || status == FinishStatus.DNS)
                throw new IllegalArgumentException("A driver who did not start has no stints");
            if(stints.get(stints.size() - 1).stopMillis() != 0)
                throw new IllegalArgumentException("The last stint ends with the race");
        }
        if(restartRolls == null || restartRolls.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("Restart rolls must not be null");
        restartRolls = java.util.List.copyOf(restartRolls);
        if(lapsLed == null)
            throw new IllegalArgumentException("Laps led must not be null; use empty() for none");
        if(lapsLed.isPresent() && (lapsLed.getAsInt() < 0 || lapsCompleted.isEmpty() || lapsLed.getAsInt() > lapsCompleted.getAsInt()))
            throw new IllegalArgumentException("Laps led must be between 0 and the laps completed, for a driver who raced");
        if(stagePoints < 0)
            throw new IllegalArgumentException("Stage points must not be negative");
        if(car < 0)
            throw new IllegalArgumentException("Car must not be negative");
        if(points < stagePoints)
            throw new IllegalArgumentException("Points include the stage points");
        // 2.1: a starter keeps its qualifying points (IMSA) whatever happens in the race; World checks the exact sum
        if(points > stagePoints && !status.isClassified() && !pole && gridPosition.isEmpty())
            throw new IllegalArgumentException("Only classified drivers, starters with qualifying points or the pole sitter can score points");
        if(fastestLap && !status.isEligibleForFastestLap())
            throw new IllegalArgumentException(status.getDisplayName() + " is not eligible for fastest lap");
    }

    private static void checkRoll(int roll, String label){
        if(roll < 1)
            throw new IllegalArgumentException(label + " must be at least 1");
    }

    // True if both entries are the same shared car (same team and car)
    public boolean sameCar(RaceEntry other){
        return car > 0 && car == other.car && teamId == other.teamId;
    }

    // What the fastest lap goes by: the race roll, or the best stint with pit stops
    public int fastestLapRoll(){
        return Stint.bestRoll(stints, raceRoll.getAsInt());
    }

    // Pit stops made (2.0)
    public int stops(){
        return Math.max(0, stints.size() - 1);
    }

    // Stages won (first at a stage's end)
    public int stageWins(){
        return (int) stagePositions.stream().filter(p -> p == 1).count();
    }

    // Driver rating + driver track adjustment + team rating + team track adjustment, at race time
    public double effectiveRating(){
        return Math.round((driverRating + driverTrackAdjustment + teamRating + teamTrackAdjustment) * 100.0) / 100.0;
    }
}
