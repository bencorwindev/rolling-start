package io.rollingstart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// 2.0, Organization mode: what was spent on cars and facilities before each season, and what the
// player's cars were like as each one started. Changes happen in offseason step 12, rolled by
// DevelopmentEngine.
public final class DevelopmentBook {
    // Everything one organization spent before a season
    public record Spent(int season, long organizationId, long amount){}
    // One of the player's cars at the start of a season
    public record Car(int season, long teamId, double aerodynamics, double chassis, double reliability, double pitCrew, double facilities, Long powertrainId, Double powertrain){}

    private final World world;
    private final Map<Integer, Map<Long, Long>> spent = new LinkedHashMap<>();   // season, then organization
    private final List<Development> developments = new ArrayList<>();             // the player's, oldest first
    private final List<Car> cars = new ArrayList<>();                             // the player's, oldest first
    private int doneFor;                                                          // the last season everyone developed for

    DevelopmentBook(World world){
        this.world = world;
    }

    // ---------------------------------------------------------------- changes

    public void spend(long organizationId, long amount){
        world.requireDevelopment("Spending on cars");
        if(amount < 1)
            throw new IllegalArgumentException("Spend something or nothing");
        world.organization(organizationId).adjustBalance(-amount);
        spent.computeIfAbsent(world.upcomingYear(), k -> new LinkedHashMap<>()).merge(organizationId, amount, Math::addExact);
    }
    public void changeFacilities(long teamId, double facilities){
        world.requireDevelopment("Changing facilities");
        world.team(teamId).changeFacilities(facilities);
    }
    public void record(Development development){
        world.requireDevelopment("Development");
        developments.add(development);
    }
    public void done(){
        world.requireDevelopment("Development");
        doneFor = world.upcomingYear();
    }
    // The player's cars as a season starts
    void seasonStarts(int year){
        world.playerOrganization().ifPresent(o -> world.activeTeamsOf(o.getId()).forEach(t -> cars.add(now(t, year))));
    }

    // ---------------------------------------------------------------- lookups

    // Whether everyone has developed for the coming season
    public boolean isDone(){
        return doneFor == world.upcomingYear();
    }
    public long spentBy(long organizationId, int season){
        return spent.getOrDefault(season, Map.of()).getOrDefault(organizationId, 0L);
    }
    public List<Development> developments(){
        return Collections.unmodifiableList(developments);
    }
    public Optional<Car> car(long teamId, int season){
        return cars.stream().filter(c -> c.teamId() == teamId && c.season() == season).findFirst();
    }
    public Car now(Team t, int year){
        CarParts parts = t.getCarParts();
        Optional<Powertrain> p = world.series(t.getSeriesId()).isSpec() ? Optional.empty() : t.getPowertrainId().map(world::powertrain);
        return new Car(year, t.getId(), parts.aerodynamics(), parts.chassis(), parts.reliability(), t.getPitCrew(), t.getFacilities(),
            p.map(Powertrain::getId).orElse(null), p.map(x -> (x.getPerformance() + x.getReliability()) / 2).orElse(null));
    }

    // ---------------------------------------------------------------- saves

    record Save(int doneFor, List<Spent> spent, List<Development> developments, List<Car> cars){}

    Save toSave(){
        if(doneFor == 0 && spent.isEmpty() && cars.isEmpty())
            return null;
        List<Spent> rows = new ArrayList<>();
        spent.forEach((season, by) -> by.forEach((organization, amount) -> rows.add(new Spent(season, organization, amount))));
        return new Save(doneFor, rows, List.copyOf(developments), List.copyOf(cars));
    }

    void restore(Save save){
        if(save == null)
            return;
        doneFor = save.doneFor();
        for(Spent s : save.spent()){
            world.organization(s.organizationId());
            spent.computeIfAbsent(s.season(), k -> new LinkedHashMap<>()).put(s.organizationId(), s.amount());
        }
        for(Development d : save.developments()){
            if(d.teamId() != null)
                world.team(d.teamId());
            if(d.powertrainId() != null)
                world.powertrain(d.powertrainId());
            developments.add(d);
        }
        for(Car c : save.cars()){
            world.team(c.teamId());
            cars.add(c);
        }
    }
}
