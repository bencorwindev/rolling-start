package io.rollingstart;

import java.util.OptionalLong;

// 2.1: how one race of a season differs from its series' usual race. A sprint is a short
// extra race at the same track in the same week, just before a race of the series; it takes
// no place among the week's races (Season.MAX_RACES_PER_WEEK counts the others). Its grid
// can reverse the top `reversedGrid` qualifiers (F2 10, F3 12; 0 keeps the order). Any race
// can be scored by its own scoring system, as WEC's 6 h, 8–10 h and 24 h scales; empty
// uses the series'. Sprint wins, podiums and poles are counted apart from races'.
public record RaceFormat(boolean sprint, int reversedGrid, OptionalLong scoringSystemId) {
    public static final RaceFormat NORMAL = new RaceFormat(false, 0, OptionalLong.empty());

    public RaceFormat {
        if(scoringSystemId == null)
            throw new IllegalArgumentException("Scoring system must not be null; use empty() for the series'");
        if(reversedGrid < 0)
            throw new IllegalArgumentException("The reversed part of the grid must not be negative");
        if(reversedGrid > 0 && !sprint)
            throw new IllegalArgumentException("Only a sprint can have a reversed grid");
    }

    public static RaceFormat sprint(int reversedGrid, OptionalLong scoringSystemId){
        return new RaceFormat(true, reversedGrid, scoringSystemId);
    }
    public static RaceFormat scoredBy(long scoringSystemId){
        return new RaceFormat(false, 0, OptionalLong.of(scoringSystemId));
    }

    public boolean isNormal(){
        return equals(NORMAL);
    }
}
