package io.rollingstart;

import java.util.List;

// A series' playoffs: the last races of the calendar decide the title.
//
// After the regular season, `qualifiers` drivers go through: regular-season race
// winners first (by wins, then regular-season position), the rest by regular-season
// position. Each round runs `races` races; at its start every playoff driver's points
// reset to their banked playoff points, a race winner in the round goes through, and the
// rest of the `advancing` places go on points (best finish in the round, then
// regular-season position, breaking ties). The final round's `finalRaces` decide the
// champion among the finalists: the best finisher in its last race, or the most points
// scored in it (everyone level at the start).
//
// Playoff points: winPoints per win and stageWinPoints per stage win (regular season and
// playoffs alike), plus seedBonus by regular-season position (first, second, ...) for
// qualifiers. Drivers eliminated, or never in, keep racing for points.
public record PlayoffFormat(int qualifiers, List<Round> rounds, int finalRaces, FinalRule finalRule,
                            int winPoints, int stageWinPoints, List<Integer> seedBonus) {
    public enum FinalRule { BEST_FINISHER, MOST_POINTS }

    // A round before the final: its races and how many drivers go through
    public record Round(int races, int advancing){
        public Round {
            if(races < 1)
                throw new IllegalArgumentException("A playoff round needs at least one race");
            if(advancing < 2)
                throw new IllegalArgumentException("At least two drivers go through each round");
        }
    }

    public PlayoffFormat {
        if(qualifiers < 2)
            throw new IllegalArgumentException("At least two drivers qualify for the playoffs");
        if(rounds == null || rounds.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("Playoff rounds must not be null");
        rounds = List.copyOf(rounds);
        int field = qualifiers;
        for(Round round : rounds){
            if(round.advancing() >= field)
                throw new IllegalArgumentException("Each round must cut the field: " + field + " drivers can't send " + round.advancing() + " through");
            field = round.advancing();
        }
        if(finalRaces < 1)
            throw new IllegalArgumentException("The final needs at least one race");
        if(finalRule == null)
            throw new IllegalArgumentException("The final needs a rule");
        if(winPoints < 0 || stageWinPoints < 0)
            throw new IllegalArgumentException("Playoff points must not be negative");
        if(seedBonus == null || seedBonus.stream().anyMatch(java.util.Objects::isNull))
            throw new IllegalArgumentException("Seed bonus must not be null");
        seedBonus = List.copyOf(seedBonus);
        for(int i = 0; i < seedBonus.size(); i++)
            if(seedBonus.get(i) < 0 || (i > 0 && seedBonus.get(i) > seedBonus.get(i - 1)))
                throw new IllegalArgumentException("Seed bonus must not be negative and must descend");
    }

    // NASCAR-style: 16 drivers, rounds of three races cutting to 12, 8 and 4, a one-race final
    public static PlayoffFormat preset(){
        return new PlayoffFormat(16, List.of(new Round(3, 12), new Round(3, 8), new Round(3, 4)), 1, FinalRule.BEST_FINISHER,
            5, 1, List.of(15, 10, 8, 7, 6, 5, 4, 3, 2, 1));
    }

    // Races in the playoffs, final included
    public int totalRaces(){
        return rounds.stream().mapToInt(Round::races).sum() + finalRaces;
    }

    // Drivers in the final
    public int finalists(){
        return rounds.isEmpty() ? qualifiers : rounds.get(rounds.size() - 1).advancing();
    }

    public int seedBonusFor(int regularSeasonPosition){
        return regularSeasonPosition >= 1 && regularSeasonPosition <= seedBonus.size() ? seedBonus.get(regularSeasonPosition - 1) : 0;
    }
}
