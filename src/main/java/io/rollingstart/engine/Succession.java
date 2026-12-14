package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Gender;
import io.rollingstart.LegacyRules;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.Owner;
import io.rollingstart.OwnerRules;
import io.rollingstart.Ownership;
import io.rollingstart.Player;
import io.rollingstart.SaleOffer;
import io.rollingstart.StartingMoney;
import io.rollingstart.World;
import java.util.Objects;
import java.util.Optional;

// 2.0, Organization mode: selling the player's organization, and retiring: an heir takes over the
// organization and the family's money, or the organization goes to a computer owner and the player
// starts again as somebody new, or just watches. All in offseason step 4, before new teams join.
public final class Succession {
    private final DiceRoller dice;
    private final NameGenerator names;

    public Succession(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    // ---------------------------------------------------------------- selling

    // Empty when the player can sell their organization now, if there's a buyer
    public static Optional<String> whyNotSell(World world){
        Organization own = world.playerOrganization().orElse(null);
        if(own == null)
            return Optional.of("You don't own an organization");
        if(world.offseasonStep() != 4 || world.newTeamsPlanned())
            return Optional.of("Organizations are sold in the offseason, before new teams join");
        if(world.owners().currentOf(own.getId()).get().startSeason() >= world.upcomingYear())
            return Optional.of("You've only just taken over");
        return Optional.empty();
    }

    // This offseason's offer, or that nobody came
    public static Optional<SaleOffer> offer(World world){
        if(world.phase() != World.Phase.OFFSEASON || world.player().isEmpty())
            return Optional.empty();
        return world.player().get().getSaleOffer().filter(o -> o.season() == world.upcomingYear() && world.isPlayers(o.organizationId()));
    }

    // Once an offseason; somebody usually wants it, at the usual price
    public SaleOffer findBuyer(World world){
        requireSale(world);
        if(offer(world).isPresent())
            throw new IllegalStateException("You've already looked for a buyer this year");
        Organization own = world.playerOrganization().get();
        LegacyRules rules = world.getRules().legacy();
        boolean found = dice.chance(own.getBalance() < 0 ? rules.debtBuyerChance() : rules.buyerChance());
        SaleOffer offer = new SaleOffer(world.upcomingYear(), own.getId(), found ? OwnerEngine.salePrice(world, own) : null, false);
        world.recordSaleOffer(offer);
        return offer;
    }

    // What the offer is worth now: the balance may have changed since
    public static long worth(World world, SaleOffer offer){
        Organization own = world.organization(offer.organizationId());
        long usual = OwnerEngine.salePrice(world, own);
        return offer.unasked() ? Math.max(usual, Math.min(offer.price(), Math.round(usual * (1 + world.getRules().legacy().approachPremium())))) : usual;
    }

    public void sell(World world){
        requireSale(world);
        SaleOffer offer = offer(world).filter(o -> o.price() != null).orElseThrow(() -> new IllegalStateException("Nobody has offered to buy it"));
        boolean debt = world.playerOrganization().get().getBalance() < 0;
        new OwnerEngine(dice, names).sellPlayers(world, worth(world, offer), debt ? Ownership.End.SOLD_IN_DEBT : Ownership.End.SOLD);
        world.leftOrganization();
    }
    private static void requireSale(World world){
        Optional<String> why = whyNotSell(world);
        if(why.isPresent())
            throw new IllegalStateException(why.get());
    }

    // ---------------------------------------------------------------- retiring

    // At the age limit somebody else has to take over before the new season
    public static boolean mustRetire(World world){
        return world.phase() == World.Phase.OFFSEASON && world.player().filter(p -> !p.isRetired()
            && world.owners().owner(p.getOwnerId()).ageIn(world.upcomingYear()) >= world.getRules().owners().lastRetirementAge()).isPresent();
    }

    // The ages an heir can be, youngest then oldest; empty when a child would be too young
    public static Optional<int[]> heirAges(World world){
        LegacyRules rules = world.getRules().legacy();
        int oldest = Math.min(rules.oldestHeir(), world.owners().owner(world.requirePlayer().getOwnerId()).ageIn(world.upcomingYear()) - rules.generation());
        return oldest < OwnerRules.ADULT ? Optional.empty() : Optional.of(new int[]{OwnerRules.ADULT, oldest});
    }
    public static Optional<String> whyNotRetire(World world){
        Player player = world.requirePlayer();
        if(world.offseasonStep() != 4 || world.newTeamsPlanned())
            return Optional.of("You can retire in the offseason, before new teams join");
        if(player.isRetired())
            return Optional.of("You've retired");
        if(world.playerOrganization().flatMap(o -> world.owners().currentOf(o.getId())).filter(o -> o.startSeason() >= world.upcomingYear()).isPresent())
            return Optional.of("You've only just taken over");
        return Optional.empty();
    }

    // A son or daughter of the player carries on, with the organization if there is one
    public Player toHeir(World world, String name, int age, Gender gender, ManagementStyle style){
        requireRetirement(world);
        int[] ages = heirAges(world).orElseThrow(() -> new IllegalStateException("You're too young to have a grown-up child"));
        if(age < ages[0] || age > ages[1])
            throw new IllegalArgumentException("An heir must be " + ages[0] + " to " + ages[1] + " years old");
        requireDetails(name, gender, style);
        Owner old = world.owners().owner(world.requirePlayer().getOwnerId());
        Owner heir = world.owners().add(name, world.upcomingYear() - age, old.getNationality(), gender, old.getId(), 0);
        Optional<Organization> own = world.playerOrganization();
        if(own.isPresent())
            world.owners().inherit(own.get().getId(), heir.getId(), style);
        else
            world.owners().inheritFortune(old.getId(), heir.getId());
        return world.nextPlayer(heir.getId(), style);
    }

    // Somebody new with modest money, now or years after retiring
    public Player toNewOwner(World world, String name, int age, Nationality nationality, Gender gender, ManagementStyle style){
        if(!world.requirePlayer().isRetired())
            requireRetirement(world);
        else if(world.offseasonStep() != 4 || world.newTeamsPlanned())
            throw new IllegalStateException("New owners start in the offseason, before new teams join");
        requireDetails(name, gender, style);
        if(nationality == null)
            throw new IllegalArgumentException("Choose a nationality");
        if(age < OwnerRules.ADULT || age >= world.getRules().owners().lastRetirementAge())
            throw new IllegalArgumentException("An owner must be " + OwnerRules.ADULT + " to " + (world.getRules().owners().lastRetirementAge() - 1) + " years old");
        leave(world);
        Owner next = world.owners().add(name, world.upcomingYear() - age, nationality, gender, null, PlayerEngine.startingMoney(world, StartingMoney.MODEST));
        return world.nextPlayer(next.getId(), style);
    }

    // For good; the universe goes on without them
    public void stop(World world){
        requireRetirement(world);
        leave(world);
        world.retirePlayer();
    }

    private void leave(World world){
        if(world.playerOrganization().isPresent())
            new OwnerEngine(dice, names).sellPlayers(world, OwnerEngine.salePrice(world, world.playerOrganization().get()), Ownership.End.RETIRED);
    }
    private static void requireDetails(String name, Gender gender, ManagementStyle style){
        if(name == null || name.isBlank() || gender == null || style == null)
            throw new IllegalArgumentException("The new owner needs a name, a gender and a management style");
    }
    private static void requireRetirement(World world){
        Optional<String> why = whyNotRetire(world);
        if(why.isPresent())
            throw new IllegalStateException(why.get());
    }
}
