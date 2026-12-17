package io.rollingstart.engine;

import io.rollingstart.Driver;
import io.rollingstart.DriverStatus;
import io.rollingstart.DiceRoller;
import io.rollingstart.Gender;
import io.rollingstart.GenerationRules;
import io.rollingstart.Nationality;
import io.rollingstart.Team;
import io.rollingstart.TeamStatus;
import io.rollingstart.Track;
import io.rollingstart.World;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

// Offseason step 8: new drivers. Enough to fill the open race seats after counting
// eligible free agents, plus a buffer, and never fewer than the Rules minimum.
// Injured free agents and barred champions don't count as eligible.
public final class RookieGenerator {
    private final DiceRoller dice;
    private final NameGenerator names;

    public RookieGenerator(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        this.names = Objects.requireNonNull(names, "Name generator must not be null");
    }

    public List<Driver> generate(World world){
        if(world.phase() != World.Phase.OFFSEASON)
            throw new IllegalStateException("Rookies arrive in the offseason");
        int count = rookiesNeeded(world), women = womenNeeded(world);   // 2.1: women for the women-only series come first
        List<Driver> rookies = new ArrayList<>();
        for(int i = 0; i < count; i++)
            rookies.add(i < women ? woman(world) : rookie(world));
        return List.copyOf(rookies);
    }

    // 2.1: for women-only series: their open seats, plus a few, less the women free to take one
    static int womenNeeded(World world){
        int seats = openSeats(world, true);
        return seats == 0 ? 0 : Math.max(0, seats + Math.max(SPARE_WOMEN, seats / 4) - eligible(world, true));
    }
    static final int SPARE_WOMEN = 2;

    public static int rookiesNeeded(World world){
        int women = womenNeeded(world), womensSeats = openSeats(world, true);
        // The free women a women-only series needs aren't there for the others
        int spokenFor = womensSeats == 0 ? 0 : Math.min(womensSeats, eligible(world, true));
        int others = openSeats(world, false) - Math.max(0, eligible(world, false) - spokenFor) + world.getRules().generation().rookieBuffer();
        return Math.max(world.getRules().career().minRookies(), women + (womensSeats == 0 ? others : Math.max(0, others)));
    }

    private static int openSeats(World world, boolean womenOnly){
        return world.teams().stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE && world.series(t.getSeriesId()).isWomenOnly() == womenOnly).mapToInt(t -> open(world, t)).sum();
    }
    private static int open(World world, Team team){
        return world.series(team.getSeriesId()).seatsPerTeam() - world.raceDriversOf(team.getId(), world.upcomingYear(), 1).size();
    }

    // Free agents who could take a seat in every series with room (only women-only ones, or only the
    // others): not barred, and not kept from dropping down a pyramid (1.2), so the grids always fill
    private static int eligible(World world, boolean womenOnly){
        int year = world.upcomingYear();
        java.util.Set<Long> seriesWithRoom = new java.util.HashSet<>();
        for(Team team : world.teams())
            if(team.getStatus() == TeamStatus.ACTIVE && world.series(team.getSeriesId()).isWomenOnly() == womenOnly && open(world, team) > 0)
                seriesWithRoom.add(team.getSeriesId());
        int eligible = 0;
        for(Driver driver : world.drivers())
            if(driver.getStatus() != DriverStatus.RETIRED && world.raceContractOf(driver.getId(), year, 1).isEmpty()
                    && (!womenOnly || driver.getGender() == Gender.FEMALE)
                    && world.absenceCovering(driver.getId(), year, 1).isEmpty() && !isBarredAnywhere(world, driver.getId())
                    && seriesWithRoom.stream().allMatch(s -> world.mayRaceIn(driver.getId(), s)))
                eligible++;
        return eligible;
    }

    private static boolean isBarredAnywhere(World world, long driverId){
        return world.allSeries().stream().anyMatch(s -> world.isBarred(driverId, s.getId()));
    }

    private Driver rookie(World world){
        GenerationRules rules = world.getRules().generation();
        return newDriver(world, rules.rookieMinAge() + Weighted.pick(dice, rules.rookieAgeWeights()), false);
    }

    // 2.1: a rookie who's a woman whatever the share of women is
    Driver woman(World world){
        GenerationRules rules = world.getRules().generation();
        return newDriver(world, rules.rookieMinAge() + Weighted.pick(dice, rules.rookieAgeWeights()), false, true);
    }

    // A generated driver of the given age, rated as a rookie of rookieRatingAge would be: a
    // younger rookie less the progression bands' expected changes up to that age; an older,
    // experienced one (starting field) plus the expected changes since it
    Driver newDriver(World world, int age, boolean experienced){
        return newDriver(world, age, experienced, false);
    }
    Driver newDriver(World world, int age, boolean experienced, boolean woman){
        GenerationRules rules = world.getRules().generation();
        Nationality nationality = nationality(world, rules);
        boolean female = woman || rules.femaleShare() > 0 && dice.chance(rules.femaleShare());
        return rolled(world, () -> names.name(nationality, female, dice), nationality, female ? Gender.FEMALE : Gender.MALE, age, experienced);
    }

    // 1.3: a driver the user names (setup once drivers exist, or the offseason's additions and
    // calendars pauses). Rating, prodigy and specialties are rolled as for a generated driver
    // of that age, so a young one is a rookie and an older one has the expected experience.
    public Driver custom(World world, String name, Nationality nationality, Gender gender, int age){
        if(name == null || name.isBlank())
            throw new IllegalArgumentException("A driver needs a name");
        if(nationality == null || gender == null)
            throw new IllegalArgumentException("A driver needs a nationality and gender");
        if(age < MIN_CUSTOM_AGE || age > MAX_CUSTOM_AGE)
            throw new IllegalArgumentException("A new driver must be " + MIN_CUSTOM_AGE + " to " + MAX_CUSTOM_AGE);
        String trimmed = name.trim();
        return rolled(world, () -> trimmed, nationality, gender, age, true);
    }

    public static final int MIN_CUSTOM_AGE = 14, MAX_CUSTOM_AGE = 50;

    private Driver rolled(World world, java.util.function.Supplier<String> name, Nationality nationality, Gender gender, int age, boolean experienced){
        GenerationRules rules = world.getRules().generation();
        int year = world.upcomingYear();
        boolean prodigy = rules.prodigyChance() > 0 && dice.chance(rules.prodigyChance());
        double rating = Weighted.clustered(dice, rules.rookieRatingCenter(), rules.rookieRatingSpread()) + (prodigy ? rules.prodigyRatingBonus() : 0);
        for(int a = age; a < rules.rookieRatingAge(); a++)
            rating -= world.getRules().progression().ageChange(a, prodigy);
        if(experienced)
            for(int a = rules.rookieRatingAge(); a < age; a++)
                rating += world.getRules().progression().ageChange(a, prodigy);
        rating = Math.max(0.5, Math.min(2.5, Math.round(rating * 100.0) / 100.0));
        var adjustments = Specialties.roll(dice, world.getRules().progression());
        return world.addDriver(name.get(), year - age, nationality, gender, rating, adjustments, prodigy);
    }

    // Half from countries already in the universe (weighted by teams and tracks), half from anywhere
    Nationality nationality(World world, GenerationRules rules){
        Map<Nationality, Integer> local = new EnumMap<>(Nationality.class);
        for(Team team : world.teams())
            if(team.getStatus() == TeamStatus.ACTIVE)
                local.merge(team.getNationality(), 1, Integer::sum);
        for(Track track : world.tracks())
            local.merge(track.getCountry(), 1, Integer::sum);
        Nationality[] all = Nationality.values();
        if(!local.isEmpty() && rules.localNationalityShare() > 0 && dice.chance(rules.localNationalityShare())){
            List<Nationality> countries = new ArrayList<>(local.keySet());
            return countries.get(Weighted.pick(dice, countries.stream().map(local::get).toList()));
        }
        return all[dice.roll(all.length) - 1];
    }
}
