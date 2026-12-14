package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.Owner;
import io.rollingstart.Ownership;
import io.rollingstart.Player;
import io.rollingstart.ProgressionRules;
import io.rollingstart.Series;
import io.rollingstart.StartingMoney;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

// 2.0, Organization mode: the player's starting money, getting an organization (founding one,
// buying one, or being taken in by one in trouble) and what their scouts say about drivers.
public final class PlayerEngine {
    private final DiceRoller dice;

    public PlayerEngine(DiceRoller dice){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
    }

    // ---------------------------------------------------------------- money

    private static final double RESERVE = 1.5;   // founding costs, and half as much again for themselves

    // Enough to found an organization at the bottom, in the middle or at the top of this universe
    public static long startingMoney(World world, StartingMoney money){
        List<Long> costs = world.allSeries().stream().map(s -> TeamGenerator.startingBalance(world, s.getId())).sorted().toList();
        if(costs.isEmpty())
            throw new IllegalStateException("This universe has no series yet");
        double modest = costs.get(0) * RESERVE, middle = costs.get(costs.size() / 2) * RESERVE, top = costs.get(costs.size() - 1) * RESERVE;
        return Math.round(switch(money){
            case MODEST -> modest;
            case COMFORTABLE -> Math.max(middle, modest * 1.5);
            case WEALTHY -> Math.max(top, modest * 2);
        });
    }

    // The player's own money; while they build their universe, what it would be with its series as they are
    public static long money(World world){
        Player player = world.requirePlayer();
        if(player.getStartingMoney().isPresent())
            return world.allSeries().isEmpty() ? 0 : startingMoney(world, player.getStartingMoney().get());
        return world.owners().owner(player.getOwnerId()).getFortune();
    }

    // ---------------------------------------------------------------- getting an organization

    public static boolean mayFoundNow(World world){
        return world.phase() == World.Phase.SETUP ? world.drivers().isEmpty() : world.offseasonStep() == 4 && !world.newTeamsPlanned();
    }

    // With one team, in a series with room; the founding money becomes the organization's balance
    public Team found(World world, long seriesId, String organizationName, String teamName, Nationality nationality){
        Player player = requireFree(world);
        Owner owner = world.owners().owner(player.getOwnerId());
        if(!mayFoundNow(world))
            throw new IllegalStateException("You can found an organization in the offseason, before new teams join");
        if(organizationName == null || organizationName.isBlank() || teamName == null || teamName.isBlank() || nationality == null)
            throw new IllegalArgumentException("Your organization and team need names and a nationality");
        Series series = world.series(seriesId);
        if(world.activeTeamsIn(seriesId).size() >= series.getMaxTeams())
            throw new IllegalStateException(series.getName() + " is full");
        long cost = TeamGenerator.startingBalance(world, seriesId);
        if(cost > money(world))
            throw new IllegalStateException("Founding a team in " + series.getName() + " costs more than you have");
        if(player.getStartingMoney().isPresent())
            world.settleStartingMoney(money(world));
        TeamGenerator teams = new TeamGenerator(dice);
        Organization organization = world.addOrganization(organizationName.strip(), player.getStyle(), cost);
        Team team = world.phase() == World.Phase.SETUP
            ? teams.foundStartingTeam(world, seriesId, TeamGenerator.TeamDetails.existing(teamName.strip(), nationality, organization.getId()))
            : world.addPlayerTeam(teamName.strip(), seriesId, organization.getId(), nationality, teams.newTeamRating(world, seriesId), Specialties.roll(dice, world.getRules().progression()));
        world.owners().found(owner.getId(), organization.getId());
        if(world.phase() == World.Phase.OFFSEASON)
            world.votes().payEntryFee(team.getId());
        return team;
    }

    // Why the player can't found another team now; empty when they can. One an offseason, and the
    // organization needs the series' founding money in its balance (only the entry fee is spent).
    public static java.util.Optional<String> whyNoTeam(World world){
        Organization own = world.playerOrganization().orElse(null);
        if(own == null)
            return java.util.Optional.of("You don't own an organization");
        if(world.phase() != World.Phase.OFFSEASON || !mayFoundNow(world))
            return java.util.Optional.of("New teams are founded in the offseason, before the new season is planned");
        if(FinanceEngine.playerMustAct(world))
            return java.util.Optional.of("Your organization owes too much");
        if(world.activeTeamsOf(own.getId()).stream().anyMatch(t -> t.getFirstSeason() == world.upcomingYear()))
            return java.util.Optional.of("You've already founded a team this offseason");
        return java.util.Optional.empty();
    }

    // The vote that let it in or turned it down, or none when the series is short of teams
    public java.util.Optional<io.rollingstart.Proposal> foundAnother(World world, long seriesId, String name, Nationality nationality, NameGenerator names){
        java.util.Optional<String> reason = whyNoTeam(world);
        if(reason.isPresent())
            throw new IllegalStateException(reason.get());
        if(name == null || name.isBlank() || nationality == null)
            throw new IllegalArgumentException("Your team needs a name and a nationality");
        Organization own = world.playerOrganization().get();
        if(own.getBalance() < TeamGenerator.startingBalance(world, seriesId))
            throw new IllegalStateException(own.getName() + " needs a bigger balance for a team in " + world.series(seriesId).getName());
        VoteEngine votes = new VoteEngine(dice, names);
        votes.open(world);
        return votes.applyToJoin(world, seriesId, new io.rollingstart.Proposal.Applicant(name.strip(), nationality, own.getId(), null));
    }

    // An organization the player could have, and for how much; free ones are in debt
    public record Offer(long organizationId, long price){}

    // Every organization whose owner would sell, cheapest first. One in debt goes to whoever takes
    // the debt on; when the player can afford nothing at all, the poorest takes them in.
    public static List<Offer> offers(World world){
        if(world.phase() != World.Phase.OFFSEASON || !mayFoundNow(world))
            return List.of();
        List<Offer> offers = new ArrayList<>();
        for(Organization o : world.organizations())
            if(o.isActive() && !world.isPlayers(o.getId()) && world.owners().currentOf(o.getId()).filter(x -> x.startSeason() < world.upcomingYear()).isPresent())
                offers.add(new Offer(o.getId(), o.getBalance() < 0 ? 0 : OwnerEngine.price(world, o)));
        long fortune = world.owners().owner(world.requirePlayer().getOwnerId()).getFortune();
        boolean canFound = world.allSeries().stream().anyMatch(s -> world.activeTeamsIn(s.getId()).size() < s.getMaxTeams() && TeamGenerator.startingBalance(world, s.getId()) <= fortune);
        if(!canFound && offers.stream().noneMatch(o -> o.price() <= fortune))
            offers.stream().min(Comparator.comparingLong((Offer o) -> world.organization(o.organizationId()).getBalance())).ifPresent(poorest -> {
                offers.remove(poorest);
                offers.add(new Offer(poorest.organizationId(), 0));
            });
        offers.sort(Comparator.comparingLong(Offer::price).thenComparingLong(Offer::organizationId));
        return List.copyOf(offers);
    }

    public Ownership take(World world, long organizationId){
        Player player = requireFree(world);
        Offer offer = offers(world).stream().filter(o -> o.organizationId() == organizationId).findFirst()
            .orElseThrow(() -> new IllegalStateException(world.organization(organizationId).getName() + " isn't for sale now"));
        if(offer.price() > world.owners().owner(player.getOwnerId()).getFortune())
            throw new IllegalStateException(world.organization(organizationId).getName() + " costs more than you have");
        return world.owners().sell(organizationId, player.getOwnerId(), offer.price(),
            world.organization(organizationId).getBalance() < 0 ? Ownership.End.SOLD_IN_DEBT : Ownership.End.SOLD, player.getStyle());
    }

    private static Player requireFree(World world){
        Player player = world.requirePlayer();
        if(player.isRetired())
            throw new IllegalStateException("You've retired");
        if(world.playerOrganization().isPresent())
            throw new IllegalStateException("You already own " + world.playerOrganization().get().getName());
        return player;
    }

    // ---------------------------------------------------------------- scouting

    // Grades run from 1 to 20: half a red star to five red, then half a gold star to five gold.
    // `own` drivers are known well; the rest are estimates, which change a little every season.
    public record Scouting(int now, int potential, boolean own){}
    public static final int GRADES = 20;
    private static final double LOWEST = 0.5, STEP = 0.1, OWN_ERROR = 0.03, OTHER_ERROR = 0.12;

    public static Scouting scout(World world, Driver driver){
        int year = world.signingYear();
        boolean own = world.playerOrganization().filter(o -> worksFor(world, driver.getId(), o.getId(), year)).isPresent();
        ProgressionRules rules = world.getRules().progression();
        double error = own ? OWN_ERROR : OTHER_ERROR;
        double rating = driver.getRating(), best = rating + rules.potential(driver.ageAtThisTime(year), driver.isProdigy());
        int now = grade(rating + error * guess(driver.getId(), year, 1));
        return new Scouting(now, Math.max(now, grade(best + error * guess(driver.getId(), year, 2))), own);
    }

    // Race engineers get the same stars, for their skills together
    public static int grade(io.rollingstart.Engineer e){
        return grade((e.getStrategy() + e.getReactions()) / 2);
    }

    // The player's own cars and facilities get them too, a little uncertain; the same all season
    public static int grade(double part, long id, io.rollingstart.DevelopmentArea area, int year){
        return grade(part + OWN_CAR_ERROR * guess(id * 10 + area.ordinal(), year, 7));
    }
    private static final double OWN_CAR_ERROR = 0.08;

    static int grade(double rating){
        return (int) Math.max(1, Math.min(GRADES, Math.floor((rating - LOWEST) / STEP + 1e-9) + 1));
    }
    // The same -1 to 1 for a driver all season, so looking again tells nothing new
    private static double guess(long driverId, int year, int what){
        return 2 * new java.util.SplittableRandom(driverId * 1_000_003L + year * 101L + what).nextDouble() - 1;
    }

    private static boolean worksFor(World world, long driverId, long organizationId, int year){
        return world.academyOf(driverId, year).filter(a -> a.getOrganizationId() == organizationId).isPresent()
            || world.contractsOfDriver(driverId).stream().anyMatch(c -> !c.isTerminated() && c.getStartSeason() <= year && c.getEndSeason() >= year - (world.phase() == World.Phase.OFFSEASON ? 1 : 0)
                && world.team(c.getTeamId()).getOrganizationId() == organizationId);
    }
}
