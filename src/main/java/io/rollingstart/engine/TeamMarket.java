package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Organization;
import io.rollingstart.OrganizationFinances;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.TeamFinances;
import io.rollingstart.TeamSale;
import io.rollingstart.TeamSaleRules;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// 2.1: organizations sell each other single teams (see TeamSaleRules). Computer organizations trade
// at the end of offseason step 3, before any team is cut; the player buys and sells in step 4,
// before new teams join. Every team sold gets a new name.
//
// What the player is asked and offered follows from the team and the season, not from new rolls, so
// it stays the same however often they look or reload.
public final class TeamMarket {
    private final DiceRoller dice;
    private final NameGenerator names;

    public TeamMarket(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    // ---------------------------------------------------------------- what a team is worth

    public static long worth(World world, Team team){
        double average = world.activeTeamsIn(team.getSeriesId()).stream().mapToDouble(Team::getRating).average().orElse(team.getRating());
        return world.getRules().teamSales().worth(world.debtThreshold(team.getId()), team.getRating() - average);
    }

    // ---------------------------------------------------------------- the computer organizations

    public List<TeamSale> trade(World world){
        TeamSaleRules rules = world.getRules().teamSales();
        List<TeamSale> sales = new ArrayList<>();
        for(Organization seller : List.copyOf(world.organizations())){
            if(!seller.isActive() || world.isPlayers(seller.getId()))
                continue;
            List<Team> teams = world.activeTeamsOf(seller.getId()).stream().filter(t -> world.whyNotSellTeam(t.getId()).isEmpty()).toList();
            if(teams.isEmpty())
                continue;
            boolean trouble = seller.getBalance() < -world.organizationDebtThreshold(seller.getId()), debt = seller.getBalance() < 0;
            double chance = trouble ? rules.troubleSaleChance() : debt ? rules.debtSaleChance() : rules.saleChance();
            if(!(chance > 0) || !dice.chance(chance))
                continue;
            double share = trouble ? rules.troublePrice() : debt ? rules.debtPrice() : 1;
            for(Team team : teams.stream().sorted(Comparator.comparingLong((Team t) -> lastNet(world, t)).thenComparingLong(Team::getId)).toList()){   // their worst earner first
                long price = Math.round(worth(world, team) * share);
                if(trouble && seller.getBalance() + price < -(world.organizationDebtThreshold(seller.getId()) - world.debtThreshold(team.getId())))
                    continue;   // they'd have to cut another all the same
                List<Organization> buyers = buyers(world, team, price);
                if(buyers.isEmpty())
                    continue;
                Organization buyer = buyers.get(dice.draw(buyers.size()));
                sales.add(sold(world, team.getId(), buyer.getId(), price, newName(world, team, buyer)));
                break;
            }
        }
        return List.copyOf(sales);
    }

    // Computer organizations that could pay for the team and still look after it
    private static List<Organization> buyers(World world, Team team, long price){
        TeamSaleRules rules = world.getRules().teamSales();
        long host = world.hostOf(team.getSeriesId()).getId();
        return world.organizations().stream().filter(o -> o.isActive() && o.getId() != team.getOrganizationId() && !world.isPlayers(o.getId())
            && o.getBalance() - price >= Math.round(rules.reserve() * (world.organizationDebtThreshold(o.getId()) + world.debtThreshold(team.getId())))
            && world.activeTeamsOf(o.getId()).stream().filter(t -> world.hostOf(t.getSeriesId()).getId() == host).count() < rules.mostInSeries()).toList();
    }

    private static long lastNet(World world, Team team){
        return world.financesFor(team.getOrganizationId(), world.upcomingYear() - 1).flatMap(f -> f.teams().stream().filter(t -> t.teamId() == team.getId()).findFirst())
            .map(TeamFinances::net).orElse(0L);
    }

    // A name the buyer races under elsewhere (TeamGenerator.borrowedName), if nobody in the series has it, with that team's
    // flag (2.1); or a new name, with the flag of the country it comes from
    private record Named(String name, io.rollingstart.Nationality nationality){}
    private Named newName(World world, Team team, Organization buyer){
        long host = world.hostOf(team.getSeriesId()).getId();
        List<String> taken = world.teams().stream().filter(t -> world.hostOf(t.getSeriesId()).getId() == host).map(Team::getName).toList();
        return TeamGenerator.borrowedName(world, world.activeTeamsOf(buyer.getId()).stream().filter(t -> t.getId() != team.getId() && !taken.contains(t.getName())).toList(), dice)
            .map(t -> new Named(t.getName(), t.getNationality()))
            .orElseGet(() -> { TeamGenerator.TeamDetails d = new TeamGenerator(dice).randomDetails(world, names); return new Named(d.name(), d.nationality()); });
    }
    private static TeamSale sold(World world, long teamId, long buyerId, long price, Named named){
        TeamSale sale = world.sellTeam(teamId, buyerId, price, named.name());
        if(world.team(teamId).getNationality() != named.nationality())
            world.flagBoughtTeam(teamId, named.nationality());
        return sale;
    }

    // ---------------------------------------------------------------- the player buys

    // A team its owner would sell the player this offseason, and for how much
    // last: it's their only one, so their organization closes
    public record Asking(long teamId, long price, boolean inDebt, boolean last){}

    // Empty when the player can trade teams now
    public static Optional<String> whyNotTrade(World world){
        if(world.playerOrganization().isEmpty())
            return Optional.of("You don't own an organization");
        if(world.offseasonStep() != 4 || world.newTeamsPlanned())
            return Optional.of("Teams are bought and sold in the offseason, before new teams join");
        return Optional.empty();
    }

    public static List<Asking> asking(World world){
        if(whyNotTrade(world).isPresent())
            return List.of();
        List<Asking> list = new ArrayList<>();
        for(Team team : world.teams())
            if(!world.isPlayers(team.getOrganizationId()))
                asking(world, team).ifPresent(list::add);
        list.sort(Comparator.comparingLong(Asking::price).thenComparingLong(Asking::teamId));
        return List.copyOf(list);
    }
    private static Optional<Asking> asking(World world, Team team){
        if(world.whyNotSellTeam(team.getId(), true).isPresent())
            return Optional.empty();
        TeamSaleRules rules = world.getRules().teamSales();
        boolean last = world.activeTeamsOf(team.getOrganizationId()).size() == 1;
        Organization owner = world.organization(team.getOrganizationId());
        java.util.SplittableRandom random = random(world, team, 1);
        double willing = random.nextDouble(), along = random.nextDouble();
        if(owner.getBalance() < 0)
            return Optional.of(new Asking(team.getId(), Math.max(last ? -owner.getBalance() : 0, Math.round(worth(world, team) * (rules.debtPrice() + (1 - rules.debtPrice()) * along))), true, last));
        if(willing >= (last ? rules.lastAskChance() : rules.askChance()))
            return Optional.empty();
        return Optional.of(new Asking(team.getId(), Math.round(worth(world, team) * (rules.askLeast() + (rules.askMost() - rules.askLeast()) * along)), false, last));
    }

    public TeamSale buy(World world, long teamId, String newName){
        return buy(world, teamId, newName, null);
    }
    // 2.1: nationality null keeps the team's flag
    public TeamSale buy(World world, long teamId, String newName, io.rollingstart.Nationality nationality){
        requireTrade(world);
        Team team = world.team(teamId);
        if(world.isPlayers(team.getOrganizationId()))
            throw new IllegalArgumentException(team.getName() + " is yours already");
        Asking asking = asking(world, team).orElseThrow(() -> new IllegalStateException(team.getName() + " isn't for sale this year"));
        Organization own = world.playerOrganization().get();
        if(own.getBalance() < asking.price())
            throw new IllegalStateException(own.getName() + " can't afford " + team.getName());
        TeamSale sale = world.sellTeam(teamId, own.getId(), asking.price(), newName);
        if(nationality != null && nationality != team.getNationality())
            world.changeTeamNationality(teamId, nationality);
        return sale;
    }

    // ---------------------------------------------------------------- the player sells

    // What somebody would pay for one of the player's teams this offseason; organizationId is null for a newcomer
    public record Bidder(Long organizationId, long price){}

    public static Optional<String> whyNotSell(World world, Team team){
        Optional<String> why = whyNotTrade(world);
        if(why.isPresent())
            return why;
        if(!world.isPlayers(team.getOrganizationId()))
            return Optional.of("That isn't your team");
        if(world.owners().currentOf(team.getOrganizationId()).filter(o -> o.startSeason() >= world.upcomingYear()).isPresent())
            return Optional.of("You've only just taken over");
        return world.whyNotSellTeam(team.getId());
    }

    public static Optional<Bidder> bidder(World world, Team team){
        if(whyNotSell(world, team).isPresent())
            return Optional.empty();
        TeamSaleRules rules = world.getRules().teamSales();
        java.util.SplittableRandom random = random(world, team, 2);
        double comes = random.nextDouble(), along = random.nextDouble(), newcomer = random.nextDouble(), which = random.nextDouble();
        if(comes >= rules.buyerChance())
            return Optional.empty();
        long price = Math.round(worth(world, team) * (1 - rules.offerSpread() + 2 * rules.offerSpread() * along));
        List<Organization> buyers = buyers(world, team, price);
        return Optional.of(new Bidder(newcomer < rules.newcomerChance() || buyers.isEmpty() ? null : buyers.get((int) (which * buyers.size())).getId(), price));
    }

    public TeamSale sell(World world, long teamId){
        Team team = world.team(teamId);
        Optional<String> why = whyNotSell(world, team);
        if(why.isPresent())
            throw new IllegalStateException(why.get());
        Bidder bidder = bidder(world, team).orElseThrow(() -> new IllegalStateException("Nobody wants to buy " + team.getName() + " this year"));
        if(bidder.organizationId() != null)
            return sold(world, teamId, bidder.organizationId(), bidder.price(), newName(world, team, world.organization(bidder.organizationId())));
        TeamGenerator teams = new TeamGenerator(dice);
        TeamGenerator.TeamDetails details = teams.randomDetails(world, names);
        long start = TeamGenerator.startingBalance(world, team.getSeriesId());
        Organization buyer = world.addOrganization(details.newOrganizationName(), teams.managementStyle(world.getRules().generation()), Math.addExact(bidder.price(), start));
        TeamSale sale = sold(world, teamId, buyer.getId(), bidder.price(), new Named(details.name(), details.nationality()));
        new OwnerEngine(dice, names).fillGaps(world);
        return sale;
    }

    private static void requireTrade(World world){
        Optional<String> why = whyNotTrade(world);
        if(why.isPresent())
            throw new IllegalStateException(why.get());
    }

    // The same all offseason for a team; its last finances make it differ between careers
    private static java.util.SplittableRandom random(World world, Team team, int what){
        long seed = (team.getId() * 1_000_003L + world.upcomingYear()) * 31L + what;
        for(OrganizationFinances f : world.financesFor(team.getOrganizationId(), world.upcomingYear() - 1).stream().toList())
            for(TeamFinances t : f.teams())
                if(t.teamId() == team.getId())
                    seed = seed * 1_000_003L + t.net();
        return new java.util.SplittableRandom(seed);
    }
}
