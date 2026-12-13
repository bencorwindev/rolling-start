package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.PlannedTeam;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.Team;
import io.rollingstart.World;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

// Runs the offseason's twelve steps in order, calling each engine at its step.
// It keeps no state of its own: World holds the step and the new-team plan, so
// a career saved at a pause resumes exactly there, and nothing already rolled
// is rolled again.
//
// It stops where the user decides something:
//   ADDITIONS  step 4, after cuts and folds: add pyramids, series,
//              tracks or race lengths if you like, then call finishAdditions
//   NEW_TEAMS  step 4, once new teams are planned: name each one with nameTeam
//              (world.pendingNewTeams() lists them), then call advance
//   CALENDARS  step 5: add or switch scoring systems if you like (the grids are known),
//              then call confirmCalendars, with suggestedCalendars or your own
// and returns SEASON_STARTED once step 12 has started the new season.
public final class OffseasonRunner {
    public enum Pause { ADDITIONS, NEW_TEAMS, CALENDARS, SEASON_STARTED }

    private final DiceRoller dice;
    private final FinanceEngine finances;
    private final ProgressionEngine progression;
    private final TeamGenerator teams;
    private final ContractEngine contracts;
    private final RookieGenerator rookies;
    private final AcademyEngine academies;
    private final CarNumberEngine numbers;
    private final MarketEngine market;

    public OffseasonRunner(DiceRoller dice, NameGenerator names){
        this.dice = Objects.requireNonNull(dice, "Dice roller must not be null");
        Objects.requireNonNull(names, "Name generator must not be null");
        this.finances = new FinanceEngine(dice);
        this.progression = new ProgressionEngine(dice);
        this.teams = new TeamGenerator(dice);
        this.contracts = new ContractEngine(dice);
        this.rookies = new RookieGenerator(dice, names);
        this.academies = new AcademyEngine(dice);
        this.numbers = new CarNumberEngine(dice);
        this.market = new MarketEngine(dice);
    }

    // Runs steps from wherever the offseason is until the next pause
    public Pause advance(World world){
        if(world.phase() != World.Phase.OFFSEASON)
            throw new IllegalStateException("The offseason starts when the season closes");
        while(true){
            switch(world.offseasonStep()){
                case 1 -> finances.settle(world);
                case 2 -> progression.progress(world);
                case 3 -> progression.retire(world);
                case 4 -> {
                    if(!world.newTeamsPlanned()){
                        finances.cutsAndFolds(world);   // does nothing if already done
                        return Pause.ADDITIONS;
                    }
                    if(!world.pendingNewTeams().isEmpty())
                        return Pause.NEW_TEAMS;
                    finances.managementChanges(world);
                }
                case 5 -> {
                    return Pause.CALENDARS;
                }
                case 6 -> contracts.endContracts(world);
                case 7 -> contracts.reSign(world);
                case 8 -> rookies.generate(world);
                case 9 -> academies.recruit(world);
                case 10 -> market.raceMarket(world);
                case 11 -> { market.reserveMarket(world); market.enduranceMarket(world); }
                case 12 -> {
                    contracts.graduate(world);
                    numbers.assign(world);
                    world.startSeason();
                    return Pause.SEASON_STARTED;
                }
                default -> throw new IllegalStateException("Unknown offseason step " + world.offseasonStep());
            }
            world.advanceOffseason();
        }
    }

    // Ends the user's additions: new teams are planned (required teams and expansion rolls), then the offseason carries on
    public Pause finishAdditions(World world){
        requireStep(world, 4);
        if(world.newTeamsPlanned())
            throw new IllegalStateException("New teams have already been planned this offseason");
        world.planNewTeams(dice);
        return advance(world);
    }

    // Founds one planned team with the user's details; ratings, specialties and any new organization are rolled
    public Team nameTeam(World world, PlannedTeam planned, TeamGenerator.TeamDetails details){
        requireStep(world, 4);
        return teams.found(world, planned, details);
    }

    // Sets next season's calendars and carries on to the next pause (the season start)
    public Pause confirmCalendars(World world, Map<Long, List<Long>> calendars){
        return confirmCalendars(world, calendars, Map.of());
    }

    // As above, with some races given their own length (series ID to round to length)
    public Pause confirmCalendars(World world, Map<Long, List<Long>> calendars, Map<Long, Map<Integer, io.rollingstart.RaceLength>> raceLengths){
        requireStep(world, 5);
        world.setCalendars(calendars, raceLengths);
        world.advanceOffseason();
        return advance(world);
    }

    // Last season's calendars for every series that raced; a series added this offseason has none and needs one.
    // 1.3.1: calendars already set this offseason (such as ones written into a save) are suggested instead.
    public static Map<Long, List<Long>> suggestedCalendars(World world){
        if(world.upcomingCalendars().isPresent())
            return world.upcomingCalendars().get();
        Season last = world.currentSeason().orElseThrow(() -> new IllegalStateException("No season has been played"));
        Map<Long, List<Long>> calendars = new LinkedHashMap<>();
        for(Series series : world.allSeries())
            if(last.getCalendars().containsKey(series.getId()))
                calendars.put(series.getId(), List.copyOf(last.getCalendars().get(series.getId())));
        return calendars;
    }

    // Last season's races open to guests (they go with the suggested calendars)
    public static Map<Long, java.util.Set<Integer>> suggestedGuestRaces(World world){
        if(world.upcomingCalendars().isPresent())
            return world.upcomingGuestRaces();
        Season last = world.currentSeason().orElseThrow(() -> new IllegalStateException("No season has been played"));
        return Map.copyOf(last.getGuestRaces());
    }

    public Pause confirmCalendars(World world, Map<Long, List<Long>> calendars, Map<Long, Map<Integer, io.rollingstart.RaceLength>> raceLengths, Map<Long, List<Integer>> weekends,
                                  Map<Long, java.util.Set<Integer>> openToGuests){
        requireStep(world, 5);
        world.setCalendars(calendars, raceLengths, weekends, openToGuests);
        world.advanceOffseason();
        return advance(world);
    }

    // As above, with names for some races (series ID to weekend to name; the rest take their track's name)
    public Pause confirmCalendars(World world, Map<Long, List<Long>> calendars, Map<Long, Map<Integer, io.rollingstart.RaceLength>> raceLengths, Map<Long, List<Integer>> weekends,
                                  Map<Long, java.util.Set<Integer>> openToGuests, Map<Long, Map<Integer, String>> raceNames){
        requireStep(world, 5);
        world.setCalendars(calendars, raceLengths, weekends, openToGuests);
        world.setRaceNames(raceNames);
        world.advanceOffseason();
        return advance(world);
    }

    // Last season's race names (they go with the suggested calendars and weekends)
    public static Map<Long, Map<Integer, String>> suggestedRaceNames(World world){
        if(world.upcomingCalendars().isPresent())
            return world.upcomingRaceNames();
        Season last = world.currentSeason().orElseThrow(() -> new IllegalStateException("No season has been played"));
        return world.raceNamesOf(last.getYear());
    }

    // Last season's race weeks, for the series that raced (they go with the suggested calendars; the
    // same weeks give the same rounds, so last season's lengths, guest races and names still fit)
    public static Map<Long, List<Integer>> suggestedWeekends(World world){
        if(world.upcomingCalendars().isPresent())
            return world.upcomingWeeks();
        Season last = world.currentSeason().orElseThrow(() -> new IllegalStateException("No season has been played"));
        return Map.copyOf(last.getWeeks());
    }

    public Pause confirmCalendars(World world, Map<Long, List<Long>> calendars, Map<Long, Map<Integer, io.rollingstart.RaceLength>> raceLengths, Map<Long, List<Integer>> weekends){
        requireStep(world, 5);
        world.setCalendars(calendars, raceLengths, weekends);
        world.advanceOffseason();
        return advance(world);
    }

    // Last season's races with their own length, for the series that raced (they go with the suggested calendars)
    public static Map<Long, Map<Integer, io.rollingstart.RaceLength>> suggestedRaceLengths(World world){
        if(world.upcomingCalendars().isPresent())
            return world.upcomingRaceLengths();
        Season last = world.currentSeason().orElseThrow(() -> new IllegalStateException("No season has been played"));
        return Map.copyOf(last.getRaceLengths());
    }

    private static void requireStep(World world, int step){
        if(world.offseasonStep() != step)
            throw new IllegalStateException("This happens in offseason step " + step + (world.offseasonStep() > 0 ? "; the offseason is at step " + world.offseasonStep() : ""));
    }
}
