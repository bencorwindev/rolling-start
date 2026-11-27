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
        boolean fastestLap) {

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

        if(points < 0)
            throw new IllegalArgumentException("Points must not be negative");
        if(points > 0 && !status.isClassified() && !pole)
            throw new IllegalArgumentException("Only classified drivers or the pole sitter can score points");
        if(fastestLap && !status.isEligibleForFastestLap())
            throw new IllegalArgumentException(status.getDisplayName() + " is not eligible for fastest lap");
    }

    private static void checkRoll(int roll, String label){
        if(roll < 1)
            throw new IllegalArgumentException(label + " must be at least 1");
    }

    // Driver rating + driver track adjustment + team rating + team track adjustment, at race time
    public double effectiveRating(){
        return Math.round((driverRating + driverTrackAdjustment + teamRating + teamTrackAdjustment) * 100.0) / 100.0;
    }
}
