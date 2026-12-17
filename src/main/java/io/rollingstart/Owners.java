package io.rollingstart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// 2.0: who owns each organization, now and before, and the money that moved between the two. An
// owner has one organization at a time. Organizations change hands in offseason step 3, before
// teams are cut (OwnerEngine); one without an owner can get its first at any time.
public final class Owners {
    private final World world;
    private final Map<Long, Owner> owners = new LinkedHashMap<>();
    private final Map<Long, Long> byDriver = new HashMap<>();
    private final Map<Long, Ownership> ownerships = new LinkedHashMap<>();
    private final Map<Long, List<Long>> byOrganization = new HashMap<>();
    private final Map<Long, List<Long>> byOwner = new HashMap<>();
    private final List<OwnerTransfer> transfers = new ArrayList<>();

    Owners(World world){
        this.world = world;
    }

    // ---------------------------------------------------------------- changes

    // Someone who doesn't own anything yet; parentId for the heir of an owner, else null
    public Owner add(String name, int yearOfBirth, Nationality nationality, Gender gender, Long parentId, long fortune){
        requireAge(world.signingYear() - yearOfBirth);
        if(parentId != null)
            owner(parentId);
        return store(new Owner(owners.size(), name, yearOfBirth, nationality, gender, null, parentId, fortune));
    }

    // A retired driver who goes into business. An engineer has to stop being one first.
    public Owner addFormerDriver(long driverId, long fortune){
        Driver driver = world.driver(driverId);
        if(driver.getStatus() != DriverStatus.RETIRED)
            throw new IllegalStateException(driver.getName() + " is still racing");
        if(byDriver.containsKey(driverId))
            throw new IllegalStateException(driver.getName() + " has already been an owner");
        if(world.engineers().formerDriver(driverId).filter(Engineer::isActive).isPresent())
            throw new IllegalStateException(driver.getName() + " is a race engineer");
        requireAge(driver.ageAtThisTime(world.signingYear()));
        return store(new Owner(owners.size(), driver.getName(), driver.getYearOfBirth(), driver.getNationality(), driver.getGender(), driverId, null, fortune));
    }

    private void requireAge(int age){
        if(age < OwnerRules.ADULT || age >= world.getRules().owners().lastRetirementAge())
            throw new IllegalArgumentException("An owner must be " + OwnerRules.ADULT + " to " + (world.getRules().owners().lastRetirementAge() - 1) + " years old");
    }

    // The first owner of an organization without one, keeping its management style
    public Ownership start(long ownerId, long organizationId, Ownership.Start how){
        requireFree(ownerId);
        Organization organization = world.organization(organizationId);
        if(!organization.isActive())
            throw new IllegalStateException(organization.getName() + " is inactive");
        if(currentOf(organizationId).isPresent())
            throw new IllegalStateException(organization.getName() + " already has an owner");
        if(how != Ownership.Start.FIRST && how != Ownership.Start.FOUNDED)
            throw new IllegalArgumentException("Nobody owned " + organization.getName() + " before");
        return store(new Ownership(ownerships.size(), organizationId, ownerId, world.signingYear(), how, 0, null, null, null));
    }

    // A new organization founded with an owner's own money, which is now its balance
    public Ownership found(long ownerId, long organizationId){
        Owner owner = owner(ownerId);
        long cost = world.organization(organizationId).getBalance();
        if(cost > owner.getFortune())
            throw new IllegalArgumentException(owner.getName() + " can't pay that");
        Ownership started = start(ownerId, organizationId, Ownership.Start.FOUNDED);
        owner.changeFortune(owner.getFortune() - cost);
        return started;
    }

    // Setup only: an organization removed with its last team gives its founder their money back,
    // and the rest get their new IDs
    void beforeRemoval(Collection<Organization> kept){
        for(Ownership o : List.copyOf(ownerships.values())){
            Organization organization = world.organization(o.organizationId());
            if(!kept.contains(organization)){
                owner(o.ownerId()).changeFortune(owner(o.ownerId()).getFortune() + organization.getBalance());
                ownerships.remove(o.id());
            }
        }
    }
    void renumber(Map<Long, Long> organizationIds){
        List<Ownership> kept = List.copyOf(ownerships.values());
        ownerships.clear();
        byOrganization.clear();
        byOwner.clear();
        for(Ownership o : kept)
            store(new Ownership(ownerships.size(), organizationIds.get(o.organizationId()), o.ownerId(), o.startSeason(), o.start(), o.price(), o.endSeason(), o.ended(), o.lastStyle()));
    }

    // After a retirement: an heir gets the organization and the family's fortune
    public Ownership inherit(long organizationId, long heirId, ManagementStyle style){
        Ownership before = requireHandOver(organizationId);
        if(owner(heirId).getParentId().filter(p -> p == before.ownerId()).isEmpty())
            throw new IllegalArgumentException(owner(heirId).getName() + " isn't the owner's heir");
        requireFree(heirId);
        Owner old = owner(before.ownerId()), heir = owner(heirId);
        heir.changeFortune(Math.addExact(heir.getFortune(), old.getFortune()));
        old.changeFortune(0);
        return handOver(before, Ownership.End.RETIRED, heirId, Ownership.Start.INHERITED, 0, style);
    }

    // As above for an owner without an organization
    public void inheritFortune(long ownerId, long heirId){
        world.requireOwnerMarket("Handing over a fortune");
        Owner old = owner(ownerId), heir = owner(heirId);
        if(heir.getParentId().filter(p -> p == ownerId).isEmpty() || isOwner(ownerId))
            throw new IllegalArgumentException(heir.getName() + " can't take over");
        heir.changeFortune(Math.addExact(heir.getFortune(), old.getFortune()));
        old.changeFortune(0);
    }

    // The buyer pays the old owner; the organization's balance stays as it is
    public Ownership sell(long organizationId, long buyerId, long price, Ownership.End reason, ManagementStyle style){
        Ownership before = requireHandOver(organizationId);
        if(reason == null || reason == Ownership.End.CLOSED)
            throw new IllegalArgumentException("A sale needs a reason");
        requireFree(buyerId);
        Owner seller = owner(before.ownerId()), buyer = owner(buyerId);
        if(price < 0 || price > buyer.getFortune())
            throw new IllegalArgumentException(buyer.getName() + " can't pay that");
        buyer.changeFortune(buyer.getFortune() - price);
        seller.changeFortune(Math.addExact(seller.getFortune(), price));
        return handOver(before, reason, buyerId, reason == Ownership.End.SOLD_IN_DEBT ? Ownership.Start.RESCUED : Ownership.Start.BOUGHT, price, style);
    }

    private Ownership requireHandOver(long organizationId){
        world.requireOwnerMarket("Changing owners");
        Ownership now = currentOf(organizationId).orElseThrow(() -> new IllegalStateException(world.organization(organizationId).getName() + " has no owner"));
        if(now.startSeason() >= world.upcomingYear())
            throw new IllegalStateException(world.organization(organizationId).getName() + " has only just changed hands");
        return now;
    }
    private Ownership handOver(Ownership before, Ownership.End reason, long newOwner, Ownership.Start how, long price, ManagementStyle style){
        if(style == null)
            throw new IllegalArgumentException("An owner needs a management style");
        int year = world.upcomingYear();
        Organization organization = world.organization(before.organizationId());
        ownerships.put(before.id(), before.end(year - 1, reason, organization.getManagementStyle()));
        organization.takeStyle(style, year);
        return store(new Ownership(ownerships.size(), before.organizationId(), newOwner, year, how, price, null, null, null));
    }

    // The owner's own money, into the organization: any amount they have
    public void putIn(long organizationId, long amount){
        world.requireOwnerMarket("Moving an owner's money");
        Owner owner = owner(requireOwner(organizationId).ownerId());
        if(amount <= 0 || amount > owner.getFortune())
            throw new IllegalArgumentException(owner.getName() + " can put in up to $" + owner.getFortune());
        move(owner, organizationId, amount);
    }

    // Out again: part of the season's profit, and nothing while in debt
    public void takeOut(long organizationId, long amount){
        world.requireOwnerMarket("Moving an owner's money");
        Owner owner = owner(requireOwner(organizationId).ownerId());
        long most = mostOut(organizationId);
        if(amount <= 0 || amount > most)
            throw new IllegalArgumentException(owner.getName() + " can take out up to $" + most);
        move(owner, organizationId, -amount);
    }

    // What an owner may still take out after the season just played
    public long mostOut(long organizationId){
        int closed = world.upcomingYear() - 1;
        long taken = transfers.stream().filter(t -> t.organizationId() == organizationId && t.season() == closed && t.amount() < 0).mapToLong(t -> -t.amount()).sum();
        long profit = world.financesFor(organizationId, closed).map(OrganizationFinances::net).orElse(0L);
        long share = (long) Math.floor(Math.max(0, profit) * world.getRules().owners().maxWithdrawal());
        return Math.max(0, Math.min(share - taken, world.organization(organizationId).getBalance()));
    }

    private Ownership requireOwner(long organizationId){
        return currentOf(organizationId).orElseThrow(() -> new IllegalStateException(world.organization(organizationId).getName() + " has no owner"));
    }
    private void move(Owner owner, long organizationId, long amount){
        owner.changeFortune(Math.subtractExact(owner.getFortune(), amount));
        world.organization(organizationId).adjustBalance(amount);
        transfers.add(new OwnerTransfer(world.upcomingYear() - 1, organizationId, owner.getId(), amount));
    }

    // 2.1: an owner who sold their last team keeps what the organization has left
    void cashOut(long organizationId){
        long left = world.organization(organizationId).getBalance();
        if(left > 0)
            currentOf(organizationId).ifPresent(now -> move(owner(now.ownerId()), organizationId, -left));
    }

    // The organization's last team is gone
    void organizationClosed(long organizationId, int closed){
        currentOf(organizationId).ifPresent(now -> ownerships.put(now.id(),
            now.end(Math.max(closed, now.startSeason() - 1), Ownership.End.CLOSED, world.organization(organizationId).getManagementStyle())));
    }

    // The commissioner's own people: anyone who owns something, but not former drivers
    public void describe(long ownerId, String name, int yearOfBirth, Nationality nationality){
        Owner owner = owner(ownerId);
        if(owner.getDriverId().isPresent())
            throw new IllegalStateException(owner.getName() + " raced as a driver, so their details stay");
        int since = ownershipsOf(ownerId).stream().mapToInt(Ownership::startSeason).min().orElse(world.signingYear());
        if(yearOfBirth != owner.getYearOfBirth()){
            if(since - yearOfBirth < OwnerRules.ADULT)
                throw new IllegalArgumentException("They'd be under " + OwnerRules.ADULT + " when they became an owner");
            if(isOwner(ownerId))
                requireAge(world.currentSeason().map(Season::getYear).orElse(world.getFirstYear()) - yearOfBirth);
        }
        owner.describe(name, yearOfBirth, nationality);
    }

    // ---------------------------------------------------------------- lookups

    public Owner owner(long id){
        Owner owner = owners.get(id);
        if(owner == null)
            throw new IllegalArgumentException("There is no owner " + id);
        return owner;
    }
    public Collection<Owner> all(){
        return Collections.unmodifiableCollection(owners.values());
    }
    public Collection<Ownership> ownerships(){
        return Collections.unmodifiableCollection(ownerships.values());
    }
    // Who a driver is, or was, as an owner
    public Optional<Owner> formerDriver(long driverId){
        return Optional.ofNullable(byDriver.get(driverId)).map(owners::get);
    }
    // An organization's owners, oldest first
    public List<Ownership> of(long organizationId){
        return byOrganization.getOrDefault(organizationId, List.of()).stream().map(ownerships::get).toList();
    }
    public List<Ownership> ownershipsOf(long ownerId){
        return byOwner.getOrDefault(ownerId, List.of()).stream().map(ownerships::get).toList();
    }
    public Optional<Ownership> currentOf(long organizationId){
        List<Ownership> all = of(organizationId);
        return all.isEmpty() || !all.get(all.size() - 1).current() ? Optional.empty() : Optional.of(all.get(all.size() - 1));
    }
    public Optional<Ownership> ofIn(long organizationId, int season){
        return of(organizationId).stream().filter(o -> o.covers(season)).findFirst();
    }
    public boolean isOwner(long ownerId){
        return ownershipsOf(ownerId).stream().anyMatch(Ownership::current);
    }
    // How they run their organization, or ran their last
    public Optional<ManagementStyle> styleOf(long ownerId){
        List<Ownership> all = ownershipsOf(ownerId);
        if(all.isEmpty())
            return Optional.empty();
        Ownership last = all.get(all.size() - 1);
        return Optional.of(last.current() ? world.organization(last.organizationId()).getManagementStyle() : last.lastStyle());
    }
    public List<OwnerTransfer> transfers(){
        return Collections.unmodifiableList(transfers);
    }
    // Net money from an organization's owners after a season; negative when they took some out
    public long transferred(long organizationId, int season){
        return transfers.stream().filter(t -> t.organizationId() == organizationId && t.season() == season).mapToLong(OwnerTransfer::amount).sum();
    }

    private void requireFree(long ownerId){
        owner(ownerId);
        if(isOwner(ownerId))
            throw new IllegalStateException(owner(ownerId).getName() + " already owns an organization");
    }

    // ---------------------------------------------------------------- storing and saves

    private Owner store(Owner owner){
        owners.put(owner.getId(), owner);
        owner.getDriverId().ifPresent(d -> byDriver.put(d, owner.getId()));
        return owner;
    }
    private Ownership store(Ownership o){
        ownerships.put(o.id(), o);
        byOrganization.computeIfAbsent(o.organizationId(), k -> new ArrayList<>()).add(o.id());
        byOwner.computeIfAbsent(o.ownerId(), k -> new ArrayList<>()).add(o.id());
        return o;
    }

    WorldSave.OwnersSave toSave(){
        if(owners.isEmpty())
            return null;
        return new WorldSave.OwnersSave(
            owners.values().stream().map(o -> new WorldSave.OwnerSave(o.getId(), o.getName(), o.getYearOfBirth(), o.getNationality(), o.getGender(),
                o.getDriverId().orElse(null), o.getParentId().orElse(null), o.getFortune())).toList(),
            List.copyOf(ownerships.values()), List.copyOf(transfers));
    }

    void restore(WorldSave.OwnersSave save){
        if(save == null)
            return;
        for(WorldSave.OwnerSave o : save.owners()){
            check(o.id() == owners.size(), "owner");
            check(o.driverId() == null || (world.driver(o.driverId()).getStatus() == DriverStatus.RETIRED && !byDriver.containsKey(o.driverId())), "owner");
            check(o.parentId() == null || owners.containsKey(o.parentId()), "owner");
            store(new Owner(o.id(), o.name(), o.yearOfBirth(), o.nationality(), o.gender(), o.driverId(), o.parentId(), o.fortune()));
        }
        for(Ownership o : save.ownerships()){
            check(o.id() == ownerships.size(), "ownership");
            owner(o.ownerId());
            Organization organization = world.organization(o.organizationId());
            check(!o.current() || organization.isActive(), "ownership");
            for(Ownership other : of(o.organizationId()))
                check(!other.current() && other.endSeason() < o.startSeason(), "ownership");
            check(!isOwner(o.ownerId()), "ownership");
            store(o);
        }
        for(OwnerTransfer t : save.transfers()){
            owner(t.ownerId());
            world.organization(t.organizationId());
            transfers.add(t);
        }
    }

    private static void check(boolean valid, String what){
        if(!valid)
            throw new IllegalArgumentException("The save has an invalid " + what);
    }
}
