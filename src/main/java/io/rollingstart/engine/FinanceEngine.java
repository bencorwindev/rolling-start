package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.FinanceRules;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Organization;
import io.rollingstart.OrganizationFinances;
import io.rollingstart.Team;
import io.rollingstart.TeamFinances;
import io.rollingstart.TeamStatus;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

// Money: settling each season (step 1), cuts and folds and management changes
// (step 4), and the salary asks and spending limits the market uses.
public final class FinanceEngine {
    private final DiceRoller dice;

    public FinanceEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    // Step 1: every active organization settles; only the random sponsorship is rolled here
    public List<OrganizationFinances> settle(World world){
        requireStep(world, 1);
        int year = world.currentSeason().get().getYear();
        List<OrganizationFinances> records = new ArrayList<>();
        for(Organization organization : List.copyOf(world.organizations())){
            if(!organization.isActive() || world.financesFor(organization.getId(), year).isPresent())
                continue;
            Map<Long, Long> random = new HashMap<>();
            for(Team team : world.teamsOf(organization.getId()))
                if(team.getStatus() == TeamStatus.ACTIVE && team.getFirstSeason() <= year)
                    random.put(team.getId(), Math.round(dice.fraction() * world.maxRandomSponsorship(team.getId(), year)));
            records.add(world.settleSeasonFinances(organization.getId(), random));
        }
        return List.copyOf(records);
    }

    // Step 4, first: an organization below its debt threshold cuts the team with the
    // worst net result last season (one per offseason); with one team left, it folds
    public List<Team> cutsAndFolds(World world){
        requireStep(world, 4);
        int closed = world.currentSeason().get().getYear();
        List<Team> cut = new ArrayList<>();
        for(Organization organization : List.copyOf(world.organizations())){
            if(!organization.isActive() || organization.getBalance() >= -world.organizationDebtThreshold(organization.getId()))
                continue;
            boolean alreadyCut = world.cutThisOffseason(organization.getId());
            if(alreadyCut || world.isPlayers(organization.getId()))   // 2.0: the player decides
                continue;
            Map<Long, Long> nets = new HashMap<>();
            world.financesFor(organization.getId(), closed).ifPresent(f -> f.teams().forEach(t -> nets.put(t.teamId(), t.net())));
            Optional<Team> worst = world.activeTeamsOf(organization.getId()).stream()
                .min(Comparator.comparingLong((Team t) -> nets.getOrDefault(t.getId(), 0L)).thenComparingLong(Team::getId));
            if(worst.isPresent()){
                world.foldTeam(worst.get().getId());
                cut.add(worst.get());
            }
        }
        return List.copyOf(cut);
    }

    // Organization mode (2.0): the player's organization is below its debt threshold, so they
    // have to put in money or cut a team before the offseason goes on
    public static boolean playerMustAct(World world){
        return world.offseasonStep() == 4 && !world.newTeamsPlanned() && world.playerOrganization()
            .filter(o -> o.getBalance() < -world.organizationDebtThreshold(o.getId()) && !world.cutThisOffseason(o.getId())).isPresent();
    }

    // Step 4, after cuts: each organization may change style by one step (new ones keep their rolled style)
    public void managementChanges(World world){
        requireStep(world, 4);
        int closed = world.currentSeason().get().getYear();
        FinanceRules rules = world.getRules().finance();
        for(Organization organization : List.copyOf(world.organizations())){
            if(!organization.isActive() || organization.getLastStyleChangeSeason() == closed + 1 || organization.getFoundedSeason() > closed || world.isPlayers(organization.getId()))
                continue;
            boolean afterCut = world.cutThisOffseason(organization.getId());
            boolean oneTeamLeft = world.activeTeamsOf(organization.getId()).size() == 1;
            double chance = rules.styleChangeBase() + (afterCut ? rules.styleChangeAfterCut() : 0)
                + rules.styleChangePerDebtSeason() * debtStreak(world, organization.getId())
                - (lastSeasonProfitable(world, organization.getId(), closed) ? rules.styleChangeAfterProfit() : 0);
            chance = Math.max(0, Math.min(1, chance));
            if(chance == 0 || !dice.chance(chance))
                continue;
            ManagementStyle current = organization.getManagementStyle();
            List<ManagementStyle> options = current.possibleChanges(afterCut, oneTeamLeft).stream().sorted().toList();
            if(options.isEmpty())
                continue;
            List<Integer> weights = options.stream()
                .map(o -> afterCut && distanceFromNeutral(o) < distanceFromNeutral(current) ? rules.centerWeight() : 1).toList();
            world.changeManagementStyle(organization.getId(), options.get(Weighted.pick(dice, weights)));
        }
    }

    // A driver's salary ask for a seat at this team: the tier minimum times their value score
    public static long salaryAsk(World world, long driverId, long teamId){
        Driver driver = world.driver(driverId);
        int age = driver.ageAtThisTime(world.signingYear());
        double potential = world.getRules().progression().potential(age, driver.isProdigy());
        double multiplier = world.getRules().finance().askMultiplier(driver.getRating(), potential, world.careerStats(driverId).championships());
        return Math.round(world.minimumSalary(teamId) * multiplier);
    }

    // 2.0: the most an organization's staff offer a driver: the ask times what its style bids
    public static long bid(World world, long driverId, long teamId){
        ManagementStyle style = world.organization(world.team(teamId).getOrganizationId()).getManagementStyle();
        return Math.round(salaryAsk(world, driverId, teamId) * world.getRules().finance().bid(style));
    }

    // How much an organization may spend on new contracts: the minimum salaries for its open
    // seats, or more when the season's salaries its style allows leave it
    public static long spendingLimit(World world, long organizationId){
        long openSeatMinimums = 0;
        for(Team team : world.activeTeamsOf(organizationId)){
            int open = world.openRaceSeats(team.getId());
            openSeatMinimums += (long) Math.max(0, open) * world.minimumSalary(team.getId());
        }
        return Math.max(openSeatMinimums, salariesAllowed(world, organizationId) - world.committedSalaries(organizationId));
    }

    // 2.0: the salaries an organization's style allows for a season (FinanceRules)
    public static long salariesAllowed(World world, long organizationId){
        FinanceRules rules = world.getRules().finance();
        Organization organization = world.organization(organizationId);
        ManagementStyle style = organization.getManagementStyle();
        long threshold = world.organizationDebtThreshold(organizationId);
        long room = 0;
        for(Team team : world.activeTeamsOf(organizationId))
            room += world.payRoom(team.getId());
        double wanted = room * rules.payShare(style) + Math.max(0, organization.getBalance() - rules.savingsCushion() * threshold) * rules.savingsShare(style);
        return Math.round(Math.max(0, Math.min(wanted, organization.getBalance() + rules.debtAllowed(style) * threshold)));
    }

    // Rolled at signing; at most one pay driver per team
    public boolean rollPayDriver(World world, long teamId){
        int year = world.signingYear();
        int round = world.signingRound();
        boolean hasOne = world.contractsOfTeam(teamId).stream().anyMatch(c -> c.isPayDriver() && c.isActiveIn(year, round));
        double chance = world.getRules().finance().payDriverChance();
        return !hasOne && chance > 0 && dice.chance(chance);
    }

    // Seasons in a row, counting back from the last, that ended in debt
    public static int debtStreak(World world, long organizationId){
        List<OrganizationFinances> history = world.financesOf(organizationId);
        int streak = 0;
        for(int i = history.size() - 1; i >= 0 && history.get(i).inDebt(); i--)
            streak++;
        return streak;
    }

    private static boolean lastSeasonProfitable(World world, long organizationId, int year){
        return world.financesFor(organizationId, year).map(f -> f.net() > 0).orElse(false);
    }

    private static int distanceFromNeutral(ManagementStyle style){
        return Math.abs(style.ordinal() - ManagementStyle.NEUTRAL.ordinal());
    }

    private static void requireStep(World world, int step){
        if(world.offseasonStep() != step)
            throw new IllegalStateException("This runs in offseason step " + step + (world.offseasonStep() > 0 ? "; the offseason is at step " + world.offseasonStep() : ""));
    }

    // Sum of a team's net results over every settled season, for reports
    public static long lifetimeNet(World world, long teamId){
        long total = 0;
        for(OrganizationFinances record : world.financesOf(world.team(teamId).getOrganizationId()))
            for(TeamFinances line : record.teams())
                if(line.teamId() == teamId)
                    total += line.net();
        return total;
    }
}
