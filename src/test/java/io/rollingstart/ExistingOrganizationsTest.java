package io.rollingstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.engine.NameGenerator;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.QuickStart;
import io.rollingstart.engine.SeasonRunner;
import io.rollingstart.engine.TeamGenerator;
import java.util.Random;
import org.junit.jupiter.api.Test;

// 2.1: existing organizations found new teams, under a name one of their teams races under
public class ExistingOrganizationsTest {
    @Test void theyTakeTheirOwnNames(){
        int existing = 0;
        for(int seed = 0; seed < 3; seed++){
            RandomDiceRoller dice = new RandomDiceRoller(new Random(seed));
            NameGenerator names = new NameGenerator();
            Rules d = Rules.defaults();
            Rules rules = new Rules(d.race(), d.timing(), d.injuries(), d.progression(), d.retirement(), d.generation(), d.contracts(), d.finance(),
                new UniverseRules(d.universe().minTeamsFloor(), 0.5, 2, 1.0), d.career(), d.market(), d.economy(), d.academy(), d.midSeason(), d.carNumbers(), d.hallOfFame(),
                d.car(), d.pit(), d.engineers(), d.events(), d.owners(), d.offers(), d.transfers(), d.spending(), d.votes(), d.legacy(), d.teamSales());
            World w = QuickStart.create(rules, 2026, dice, names);
            for(Organization o : w.organizations())
                w.adjustBalance(o.getId(), 100_000_000);   // everyone can afford it
            SeasonRunner seasons = new SeasonRunner(dice);
            OffseasonRunner runner = new OffseasonRunner(dice, names);
            TeamGenerator teams = new TeamGenerator(dice);
            for(int i = 0; i < 6; i++){
                seasons.finishSeason(w);
                OffseasonRunner.Pause pause = runner.advance(w);
                for(int guard = 0; pause != OffseasonRunner.Pause.SEASON_STARTED; guard++){
                    assertTrue(guard < 60);
                    pause = switch(pause){
                        case ADDITIONS -> runner.finishAdditions(w);
                        case NEW_TEAMS -> {
                            for(PlannedTeam planned : w.pendingNewTeams())
                                runner.nameTeam(w, planned, teams.newTeamDetails(w, planned.seriesId(), names));
                            yield runner.advance(w);
                        }
                        case CALENDARS -> runner.confirmVoted(w);
                        default -> runner.advance(w);
                    };
                }
            }
            for(Team t : w.teams()){
                if(t.getFirstSeason() == 2026 || !t.getSales().isEmpty())
                    continue;
                // the organization's teams the season before (one may have been sold since, under a new name)
                long owner = t.getOrganizationId(t.getFirstSeason());
                var others = w.teams().stream().filter(x -> x.getFirstSeason() < t.getFirstSeason() && x.getOrganizationId(t.getFirstSeason() - 1) == owner).toList();
                if(others.isEmpty())
                    continue;   // a new organization
                existing++;
                assertTrue(others.stream().anyMatch(x -> x.getName(t.getFirstSeason() - 1).equals(t.getName(t.getFirstSeason()))), t.getName());
                long host = w.hostOf(t.getSeriesId()).getId();
                assertEquals(1, w.teams().stream().filter(x -> x.getOrganizationId(t.getFirstSeason()) == t.getOrganizationId(t.getFirstSeason()) && w.hostOf(x.getSeriesId()).getId() == host
                    && x.getFirstSeason() <= t.getFirstSeason() && (x.getStatus() == TeamStatus.ACTIVE || x.getFoldedSeason() >= t.getFirstSeason())).count(), t.getName() + " " + w.teams().stream().filter(x -> x.getOrganizationId(t.getFirstSeason()) == t.getOrganizationId(t.getFirstSeason())).map(x -> x.getName() + "/" + x.getSeriesId() + "/" + x.getFirstSeason() + "/" + x.getStatus() + x.getFoldedSeason() + "/" + x.getSales()).toList());
            }
        }
        assertTrue(existing > 0);
    }
}
