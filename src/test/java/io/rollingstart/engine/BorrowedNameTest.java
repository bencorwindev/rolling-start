package io.rollingstart.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.RandomDiceRoller;
import io.rollingstart.Rules;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

// 2.1: a new or bought team races under one of its organization's names, likelier the more
// prestigious the series it comes from and less likely the more teams have used it
public class BorrowedNameTest {
    @Test void prestigeAttractsAndUseWearsOff(){
        RandomDiceRoller dice = new RandomDiceRoller(new Random(5));
        NameGenerator names = new NameGenerator();
        World w = QuickStart.create(Rules.defaults(), 2026, dice, names);
        Comparator<Team> prestige = Comparator.comparingDouble((Team t) -> w.seatScore(w.series(t.getSeriesId())));
        Team top = w.teams().stream().max(prestige).get(), low = w.teams().stream().min(prestige).get();
        double topScore = w.seatScore(w.series(top.getSeriesId())), lowScore = w.seatScore(w.series(low.getSeriesId()));
        assertTrue(topScore > 2 * lowScore);
        List<Team> both = List.of(low, top);
        assertTrue(share(w, both, top, dice) > 0.6);

        // Three more teams under the top name: now it's used four times as much
        new SeasonRunner(dice).finishSeason(w);
        new OffseasonRunner(dice, names).advance(w);
        assertEquals(4, w.offseasonStep());
        List<Team> others = w.teams().stream().filter(t -> t.getId() != top.getId() && t.getId() != low.getId() && w.hostOf(t.getSeriesId()).getId() != w.hostOf(top.getSeriesId()).getId()).limit(3).toList();
        assertEquals(3, others.size());
        others.forEach(t -> w.renameTeam(t.getId(), top.getName()));
        double expected = (topScore / 4) / (topScore / 4 + lowScore);
        assertEquals(expected, share(w, both, top, dice), 0.05);

        assertTrue(TeamGenerator.borrowedName(w, List.of(), dice).isEmpty());
        assertEquals(top, TeamGenerator.borrowedName(w, List.of(top), dice).get());
    }

    private static double share(World w, List<Team> candidates, Team team, RandomDiceRoller dice){
        int hits = 0, runs = 4000;
        for(int i = 0; i < runs; i++)
            if(TeamGenerator.borrowedName(w, candidates, dice).get() == team)
                hits++;
        return hits / (double) runs;
    }
}
