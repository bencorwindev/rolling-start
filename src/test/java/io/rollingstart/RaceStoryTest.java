package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.TyreEngine;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

// 2.0: a race told lap by lap has to agree with its stored result
public class RaceStoryTest {
    private static World season(int seed, boolean pits, int stages){
        TestWorld.keepRules = true;   // weather, safety cars and retirements as in the game
        try {
            TestWorld w = new TestWorld();
            w.world.changeStages(w.formula.getId(), stages);
            if(pits)
                new TyreEngine(new RandomDiceRoller(new Random(seed)), TestWorld.NAMES).supply(w.world, w.formula.getId());
            w.signFullGrid();
            w.start(12);
            new SeasonRunner(new RandomDiceRoller(new Random(seed))).finishSeason(w.world);
            return w.world;
        } finally {
            TestWorld.keepRules = false;
        }
    }

    // Races from before 2.0 may have been scored by other rules: cars that retired still belong in the field
    @Test void otherScoringRulesDontPutTheRetiredInFront(){
        World world = season(3, false, 1);
        RaceRules now = world.getRules().race();
        int led = 0, laps = 0;
        for(RaceResult r : world.raceResults()){
            List<RaceEntry> scaled = r.getEntries().stream().map(e -> scaled(e, 0.25)).toList();
            RaceStory story = world.storyOf(new RaceResult(r.getId(), r.getSeason(), r.getRound(), r.getSeriesId(), r.getTrackId(), r.getScoringSystemId(), r.getTotalLaps(), r.getStageEndLaps(), scaled, r.getConditions()));
            RaceStory same = world.storyOf(r);
            for(int i = 0; i < story.lines().size(); i++)
                if(story.lines().get(i).entry().status() != FinishStatus.DSQ)
                    for(int lap = 0; lap <= story.lines().get(i).laps(); lap++){
                        laps++;
                        led += story.lines().get(i).at(lap) == same.lines().get(i).at(lap) ? 1 : 0;
                    }
        }
        assertTrue(now.rollBase() > 0 && led > 0.98 * laps, led + " of " + laps);
    }
    private static RaceEntry scaled(RaceEntry e, double by){
        return new RaceEntry(e.driverId(), e.teamId(), e.driverRating(), e.driverTrackAdjustment(), e.teamRating(), e.teamTrackAdjustment(), e.qualifyingRoll(), e.qualifyingScore(),
            e.gridPosition(), e.raceRoll(), e.gridBonusPercent(), e.raceScore().isPresent() ? java.util.OptionalDouble.of(e.raceScore().getAsDouble() * by) : e.raceScore(), e.lapsCompleted(), e.raceTimeMillis(), e.status(),
            e.position(), e.points(), e.pole(), e.fastestLap(), e.stageRolls(), e.stagePositions(), e.stagePoints(), e.car(), e.stints(), e.restartRolls());
    }

    @Test void theStoryEndsAsTheResultDoes(){
        int cautions = 0, retired = 0, stages = 0;
        for(int seed = 1; seed <= 8; seed++){
            World world = season(seed, seed % 2 == 0, seed % 4 < 2 ? 1 : 3);
            for(RaceResult r : world.raceResults()){
                RaceStory story = world.storyOf(r);
                cautions += r.getConditions().cautions().size();
                for(int lap = 0; lap <= r.getTotalLaps(); lap++){   // places run from 1 without gaps among the cars still out
                    Set<Integer> places = new HashSet<>();
                    for(RaceStory.Line l : story.lines())
                        if(l.at(lap) > 0)
                            assertTrue(places.add(l.at(lap)));
                    for(int p : places)
                        assertTrue(lap == 0 || p <= places.size());
                }
                List<RaceStory.Line> finishers = story.lines().stream().filter(l -> l.entry().status() == FinishStatus.FINISHED)
                    .sorted(java.util.Comparator.comparingInt(l -> l.at(r.getTotalLaps()))).toList();
                for(int i = 0; i < finishers.size(); i++)
                    assertEquals(i + 1, finishers.get(i).entry().position().getAsInt());
                for(RaceStory.Line l : story.lines()){
                    RaceEntry e = l.entry();
                    assertEquals(e.gridPosition().getAsInt(), l.at(0));
                    boolean whole = e.status() == FinishStatus.FINISHED || e.status() == FinishStatus.DSQ;
                    assertEquals(whole ? r.getTotalLaps() : e.lapsCompleted().getAsInt(), l.laps());
                    retired += whole ? 0 : 1;
                    for(int k = 0; k < r.getStageEndLaps().size(); k++){
                        stages++;
                        assertEquals(e.stagePositions().get(k), l.at(r.getStageEndLaps().get(k)));
                    }
                }
                assertEquals(story.lines().stream().map(RaceStory.Line::positions).toList(), world.storyOf(r).lines().stream().map(RaceStory.Line::positions).toList());
            }
        }
        assertTrue(cautions > 0 && retired > 0 && stages > 0);
    }
}
