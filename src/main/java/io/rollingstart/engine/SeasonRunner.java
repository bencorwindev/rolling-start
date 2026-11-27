package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.RaceResult;
import io.rollingstart.Season;
import io.rollingstart.World;
import java.util.List;

// Plays the current season: each round is prepared (injuries, call-ups, lineups)
// and then raced; the season closes once every round has run.
public final class SeasonRunner {
    private final DiceRoller dice;
    private final MidSeasonEngine midSeason;
    private final RaceSimulator races;

    public SeasonRunner(DiceRoller dice){
        if(dice == null)
            throw new IllegalArgumentException("Dice roller must not be null");
        this.dice = dice;
        this.midSeason = new MidSeasonEngine(dice);
        this.races = new RaceSimulator(dice);
    }

    public List<RaceResult> runRound(World world){
        midSeason.prepareRound(world);
        return races.runRound(world);
    }

    // Runs every remaining round, then closes the season
    public Season finishSeason(World world){
        if(world.phase() != World.Phase.IN_SEASON)
            throw new IllegalStateException("There is no season in progress");
        Season season = world.currentSeason().get();
        while(world.completedRounds() < season.roundCount())
            runRound(world);
        return world.closeSeason(dice);
    }
}
