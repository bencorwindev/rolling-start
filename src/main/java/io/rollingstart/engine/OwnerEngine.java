package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.Engineer;
import io.rollingstart.Gender;
import io.rollingstart.LegacyRules;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.Organization;
import io.rollingstart.Owner;
import io.rollingstart.OwnerRules;
import io.rollingstart.Owners;
import io.rollingstart.Ownership;
import io.rollingstart.SaleOffer;
import io.rollingstart.SeatContract;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// 2.0: the computer owners' year. At the end of offseason step 3, with last season's money
// settled and before any team is cut, they retire, save their organization or sell it, get
// offers and take their share of the profit. Organizations without an owner get one when a
// career starts, when an older save is opened and once new teams are founded.
public final class OwnerEngine {
    private static final int HEIR_MIN_GAP = 22, HEIR_MAX_GAP = 38;
    private static final double LEAST_FORTUNE = 0.25;   // of the most a new owner has
    private static final double HOME_SHARE = 0.8;       // owners from their organization's country

    private final DiceRoller dice;
    private final NameGenerator names;

    public OwnerEngine(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    // ---------------------------------------------------------------- first owners

    // Every active organization without an owner gets one, who runs it the way it's run already
    public void fillGaps(World world){
        for(Organization organization : List.copyOf(world.organizations()))
            if(organization.isActive() && world.owners().currentOf(organization.getId()).isEmpty())
                firstOwner(world, organization);
    }

    private void firstOwner(World world, Organization organization){
        Owners owners = world.owners();
        OwnerRules rules = world.getRules().owners();
        boolean isNew = !world.seasons().isEmpty() && organization.getFoundedSeason() == world.signingYear();
        long threshold = world.organizationDebtThreshold(organization.getId());
        if(isNew){
            long cost = Math.max(0, organization.getBalance());   // what a new organization starts with
            Optional<Driver> founder = formerDriver(world, cost);
            if(founder.isPresent()){
                Owner owner = owners.addFormerDriver(founder.get().getId(), savings(world, founder.get()) - cost);
                owners.start(owner.getId(), organization.getId(), Ownership.Start.FOUNDED);
                return;
            }
        }
        Nationality home = home(world, organization);
        Optional<String> family = names.familyIn(organization.getName(), home);
        Owner owner = family.isPresent() ? person(world, home, family.get(), null, rules.firstAge(), rules.lastAge(), fortune(threshold, rules))
            : stranger(world, home, fortune(threshold, rules));
        owners.start(owner.getId(), organization.getId(), isNew ? Ownership.Start.FOUNDED : Ownership.Start.FIRST);
    }

    // ---------------------------------------------------------------- each offseason

    public void arrange(World world){
        for(Organization organization : List.copyOf(world.organizations())){
            Optional<Ownership> now = world.owners().currentOf(organization.getId());
            if(!organization.isActive() || now.isEmpty() || now.get().startSeason() >= world.upcomingYear())
                continue;
            OwnerRules rules = world.getRules().owners();
            if(world.isPlayers(organization.getId())){   // theirs to run; at the age limit they choose who's next (Succession)
                approach(world, organization, now.get());
                continue;
            }
            double retires = rules.retirementChance(world.owners().owner(now.get().ownerId()).ageIn(world.upcomingYear()));
            boolean changed = retires > 0 && dice.chance(retires);
            if(changed)
                succeed(world, organization);
            if(organization.getBalance() < -world.organizationDebtThreshold(organization.getId())){
                rescue(world, organization, !changed);
                continue;
            }
            if(!changed && !offer(world, organization, now.get()))
                takeProfit(world, organization);
        }
        new TeamMarket(dice, names).trade(world);   // 2.1
        fillGaps(world);
    }

    // The owner stops: an heir takes over or the organization is sold
    private void succeed(World world, Organization organization){
        Owners owners = world.owners();
        OwnerRules rules = world.getRules().owners();
        Owner old = owners.owner(owners.currentOf(organization.getId()).get().ownerId());
        ManagementStyle style = organization.getManagementStyle();
        if(dice.chance(rules.heirChance())){
            int age = Math.max(OwnerRules.ADULT, old.ageIn(world.upcomingYear()) - HEIR_MIN_GAP - dice.roll(HEIR_MAX_GAP - HEIR_MIN_GAP));
            Owner heir = person(world, old.getNationality(), names.surnameOf(old.getName(), old.getNationality()), old, age, age, 0);
            owners.inherit(organization.getId(), heir.getId(), dice.chance(rules.sameStyleChance()) ? style : newStyle(world));
            return;
        }
        long price = price(world, organization);
        owners.sell(organization.getId(), buyer(world, organization, price, 0).getId(), price, Ownership.End.RETIRED, newStyle(world));
    }

    // Teams are about to be cut: the owner pays, or someone else does, or they're cut
    private void rescue(World world, Organization organization, boolean forSale){
        Owners owners = world.owners();
        OwnerRules rules = world.getRules().owners();
        long id = organization.getId(), needed = -organization.getBalance();
        Owner owner = owners.owner(owners.currentOf(id).get().ownerId());
        double pays = rules.rescueChance(organization.getManagementStyle());
        if(owner.getFortune() >= needed && pays > 0 && dice.chance(pays)){
            owners.putIn(id, needed);
            return;
        }
        if(!forSale || !(rules.distressSaleChance() > 0) || !dice.chance(rules.distressSaleChance()))
            return;
        long price = Math.round(world.organizationDebtThreshold(id) * rules.distressPrice());
        Owner buyer = buyer(world, organization, price, needed);
        owners.sell(id, buyer.getId(), price, Ownership.End.SOLD_IN_DEBT, newStyle(world));
        owners.putIn(id, needed);
    }

    // Somebody would like the player's organization, and pays a little over the usual price
    private void approach(World world, Organization organization, Ownership now){
        LegacyRules rules = world.getRules().legacy();
        double chance = champion(world, organization) ? rules.titleApproachChance() : rules.approachChance();
        if(organization.getBalance() < 0 || tooSoon(world, now) || !(chance > 0) || !dice.chance(chance))
            return;
        long price = Math.round(price(world, organization) * (1 + rules.approachPremium() * dice.fraction()));
        world.recordSaleOffer(new SaleOffer(world.upcomingYear(), organization.getId(), price, true));
    }

    // The player's organization goes to a computer owner, who also pays off any debt
    void sellPlayers(World world, long price, Ownership.End reason){
        Organization organization = world.playerOrganization().orElseThrow(() -> new IllegalStateException("You don't own an organization"));
        long needed = Math.max(0, -organization.getBalance());
        Owner buyer = buyer(world, organization, price, needed);
        world.owners().sell(organization.getId(), buyer.getId(), price, reason, newStyle(world));
        if(needed > 0)
            world.owners().putIn(organization.getId(), needed);
    }
    // What a buyer usually pays
    public static long salePrice(World world, Organization organization){
        return organization.getBalance() < 0 ? Math.round(world.organizationDebtThreshold(organization.getId()) * world.getRules().owners().distressPrice()) : price(world, organization);
    }

    private static boolean tooSoon(World world, Ownership now){
        return world.upcomingYear() - now.startSeason() < world.getRules().owners().minSeasons();
    }
    private static boolean champion(World world, Organization organization){
        return world.activeTeamsOf(organization.getId()).stream()
            .anyMatch(t -> world.season(world.upcomingYear() - 1).finalStandings(t.getSeriesId()).filter(table -> table.teamChampion() == t.getId()).isPresent());
    }

    private boolean offer(World world, Organization organization, Ownership now){
        OwnerRules rules = world.getRules().owners();
        if(tooSoon(world, now))
            return false;
        double chance = champion(world, organization) ? rules.titleOfferChance() : rules.offerChance();
        if(!(chance > 0) || !dice.chance(chance))
            return false;
        long price = price(world, organization);
        world.owners().sell(organization.getId(), buyer(world, organization, price, 0).getId(), price, Ownership.End.SOLD, newStyle(world));
        return true;
    }

    private void takeProfit(World world, Organization organization){
        OwnerRules rules = world.getRules().owners();
        long id = organization.getId();
        long profit = world.financesFor(id, world.upcomingYear() - 1).map(f -> f.net()).orElse(0L);
        long spare = organization.getBalance() - Math.round(world.organizationDebtThreshold(id) * rules.withdrawalFloor());
        long amount = Math.min(Math.min(Math.round(profit * rules.withdrawalShare(organization.getManagementStyle())), spare), world.owners().mostOut(id));
        if(amount > 0)
            world.owners().takeOut(id, amount);
    }

    // ---------------------------------------------------------------- people

    // Someone with the price, the money the organization needs, and some left over
    private Owner buyer(World world, Organization organization, long price, long needed){
        Optional<Driver> driver = formerDriver(world, price + needed);
        if(driver.isPresent())
            return world.owners().addFormerDriver(driver.get().getId(), savings(world, driver.get()));
        return stranger(world, home(world, organization), price + needed + fortune(world.organizationDebtThreshold(organization.getId()), world.getRules().owners()));
    }

    private Owner stranger(World world, Nationality home, long fortune){
        OwnerRules rules = world.getRules().owners();
        Nationality[] all = Nationality.values();
        return person(world, dice.chance(HOME_SHARE) ? home : all[dice.draw(all.length)], null, null, rules.firstAge(), rules.lastAge(), fortune);
    }

    private Owner person(World world, Nationality nationality, String surname, Owner parent, int youngest, int oldest, long fortune){
        boolean female = dice.chance(world.getRules().generation().femaleShare());
        String name = surname == null ? names.name(nationality, female, dice) : names.relative(surname, nationality, female, parent == null ? null : parent.getName(), dice);
        int age = youngest + dice.roll(oldest - youngest + 1) - 1;
        return world.owners().add(name, world.signingYear() - age, nationality, female ? Gender.FEMALE : Gender.MALE, parent == null ? null : parent.getId(), fortune);
    }

    // A retired driver who can pay this and wants to; the richest and most successful likeliest
    private Optional<Driver> formerDriver(World world, long cost){
        OwnerRules rules = world.getRules().owners();
        if(!(rules.formerDriverChance() > 0) || !dice.chance(rules.formerDriverChance()))
            return Optional.empty();
        int year = world.signingYear();
        List<Driver> able = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        for(Driver d : world.drivers()){
            int age = d.ageAtThisTime(year);
            if(d.getStatus() != DriverStatus.RETIRED || age < OwnerRules.ADULT || age >= rules.retirementAge() || world.owners().formerDriver(d.getId()).isPresent()
                    || world.engineers().formerDriver(d.getId()).filter(Engineer::isActive).isPresent())
                continue;
            long savings = savings(world, d);
            if(savings < cost)
                continue;
            able.add(d);
            weights.add((int) (10 * Math.min(10, savings / Math.max(1.0, cost)) * (1 + world.careerStats(d.getId()).championships())));
        }
        return able.isEmpty() ? Optional.empty() : Optional.of(able.get(Weighted.pick(dice, weights)));
    }

    // What a driver kept of everything they were paid
    static long savings(World world, Driver driver){
        long earned = 0;
        for(SeatContract c : world.contractsOfDriver(driver.getId())){
            int last = !c.isTerminated() ? c.getEndSeason() : c.getTerminatedLastRound() == 0 ? c.getTerminatedSeason() - 1 : c.getTerminatedSeason();
            for(int season = c.getStartSeason(); season <= Math.min(last, c.getEndSeason()); season++)
                earned += c.salaryFor(season);
        }
        return Math.round(earned * world.getRules().owners().savedSalary());
    }

    private long fortune(long threshold, OwnerRules rules){
        return Math.round(threshold * rules.fortune() * dice.between(LEAST_FORTUNE, 1));
    }
    static long price(World world, Organization organization){
        return Math.round(world.organizationDebtThreshold(organization.getId()) * world.getRules().owners().basePrice()) + Math.max(0, organization.getBalance());
    }
    private ManagementStyle newStyle(World world){
        return new TeamGenerator(dice).managementStyle(world.getRules().generation());
    }
    // Its first team's country
    private static Nationality home(World world, Organization organization){
        return world.activeTeamsOf(organization.getId()).stream().map(Team::getNationality).findFirst().orElse(Nationality.GBR);
    }
}
