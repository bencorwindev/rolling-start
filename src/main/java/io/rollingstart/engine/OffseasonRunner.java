package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.PlannedTeam;
import io.rollingstart.Season;
import io.rollingstart.Series;
import io.rollingstart.StaffArea;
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
//   TROUBLE    step 4, only in Organization mode: the player's organization owes too much, so
//              they put in money or cut a team, then call advance
//   ADDITIONS  step 4, after cuts and folds: in Organization mode the votes (VoteEngine), otherwise add pyramids, series,
//              tracks or race lengths if you like, then call finishAdditions
//   NEW_TEAMS  step 4, once new teams are planned: name each one with nameTeam
//              (world.pendingNewTeams() lists them), then call advance
//   RE_SIGNING, ACADEMY, MARKET, RESERVES, ENGINEERS, SPENDING  steps 7, 9, 10 (before each round, then
//              with the results, before the reserves sign), 11 and 12 (before spending, then with the results), only in Organization mode and only where
//              the player decides for themselves (World.playerRuns), then call carryOn
//   CALENDARS  step 5: add or switch scoring systems if you like (the grids are known),
//              then call confirmCalendars, with suggestedCalendars or your own
// and returns SEASON_STARTED once step 12 has started the new season.
public final class OffseasonRunner {
    public enum Pause { TROUBLE, ADDITIONS, NEW_TEAMS, CALENDARS, RE_SIGNING, ACADEMY, MARKET, RESERVES, ENGINEERS, SPENDING, SEASON_STARTED }

    private final DiceRoller dice;
    private final FinanceEngine finances;
    private final ProgressionEngine progression;
    private final TeamGenerator teams;
    private final ContractEngine contracts;
    private final RookieGenerator rookies;
    private final AcademyEngine academies;
    private final CarNumberEngine numbers;
    private final MarketEngine market;
    private final PowertrainEngine powertrains;
    private final EngineerEngine engineers;
    private final OwnerEngine owners;
    private final MarketRounds rounds;
    private final DevelopmentEngine development;
    private final VoteEngine votes;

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
        this.powertrains = new PowertrainEngine(dice);
        this.engineers = new EngineerEngine(dice, names);
        this.owners = new OwnerEngine(dice, names);
        this.rounds = new MarketRounds(dice);
        this.development = new DevelopmentEngine(dice);
        this.votes = new VoteEngine(dice, names);
    }

    // Runs steps from wherever the offseason is until the next pause
    public Pause advance(World world){
        return advance(world, false);
    }

    // As advance, once the player has decided what this step waited for
    public Pause carryOn(World world){
        if(playerPause(world).isEmpty())
            throw new IllegalStateException("The offseason isn't waiting for you");
        return advance(world, true);
    }

    // What the player decides at the step the offseason has reached, if anything
    public static java.util.Optional<Pause> playerPause(World world){
        if(world.phase() != World.Phase.OFFSEASON || world.playerOrganization().isEmpty())
            return java.util.Optional.empty();
        long own = world.playerOrganization().get().getId();
        return java.util.Optional.ofNullable(switch(world.offseasonStep()){
            case 7 -> world.playerRuns(StaffArea.CONTRACTS, own) ? Pause.RE_SIGNING : null;
            case 9 -> world.playerRuns(StaffArea.ACADEMY, own) && (world.runsAcademy(own) || !world.academyMembers(own, world.upcomingYear()).isEmpty()) ? Pause.ACADEMY : null;
            case 10 -> !world.playerRuns(StaffArea.MARKET, own) ? null : MarketRounds.racesDone(world) ? Pause.RESERVES : Pause.MARKET;
            case 11 -> world.playerRuns(StaffArea.ENGINEERS, own) ? Pause.ENGINEERS : null;
            case 12 -> world.playerRuns(StaffArea.SPENDING, own) ? Pause.SPENDING : null;
            default -> null;
        });
    }

    private Pause advance(World world, boolean decided){
        if(world.phase() != World.Phase.OFFSEASON)
            throw new IllegalStateException("The offseason starts when the season closes");
        while(true){
            if(world.offseasonStep() == 10 && MarketRounds.playerRuns(world))
                rounds.open(world);
            if(!decided && playerPause(world).isPresent())
                return playerPause(world).get();
            decided = false;
            switch(world.offseasonStep()){
                case 1 -> finances.settle(world);
                case 2 -> progression.progress(world);
                case 3 -> { progression.retire(world); owners.arrange(world); }   // 2.0: owners act before teams are cut
                case 4 -> {
                    if(!world.newTeamsPlanned()){
                        finances.cutsAndFolds(world);   // does nothing if already done
                        if(FinanceEngine.playerMustAct(world))
                            return Pause.TROUBLE;
                        votes.open(world);   // 2.0, only in Organization mode
                        return Pause.ADDITIONS;
                    }
                    if(!world.pendingNewTeams().isEmpty())
                        return Pause.NEW_TEAMS;
                    owners.fillGaps(world);   // 2.0: new organizations
                    finances.managementChanges(world);
                    powertrains.arrange(world);   // 2.0: now next season's teams are known
                }
                case 5 -> {
                    return Pause.CALENDARS;
                }
                case 6 -> contracts.endContracts(world);
                case 7 -> contracts.reSign(world);
                case 8 -> rookies.generate(world);
                case 9 -> {
                    boolean waiting = playerPause(world).isPresent() && world.player().get().getAcademyAsked().isEmpty() && !world.player().get().getAcademyTargets().isEmpty();
                    academies.recruit(world);
                    if(waiting){   // 2.0: who said yes, and a second look at who's left
                        world.academyAnswered();
                        return Pause.ACADEMY;
                    }
                    world.academyTargetsDone();
                }
                case 10 -> {
                    if(world.driverMarket().isEmpty())
                        market.raceMarket(world);
                    else if(!MarketRounds.playerRuns(world))
                        rounds.finish(world);   // handed back to the staff halfway
                    else if(!MarketRounds.racesDone(world)){
                        rounds.run(world);
                        if(playerPause(world).isPresent())
                            return playerPause(world).get();
                    }
                    engineers.turnYear(world);
                    world.setDriverMarket(null);
                }
                case 11 -> { market.reserveMarket(world); world.reservesDone(); market.enduranceMarket(world); engineers.hireAndPair(world); world.engineersDone(); }
                case 12 -> {
                    if(world.player().isPresent() && !world.development().isDone()){   // 2.0
                        development.develop(world, DevelopmentEngine.Plan.NOTHING);
                        if(playerPause(world).isPresent())
                            return playerPause(world).get();
                    }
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
        if(FinanceEngine.playerMustAct(world))
            throw new IllegalStateException("Your organization owes too much: put in money or cut a team first");
        if(Succession.mustRetire(world))
            throw new IllegalStateException("It's time to retire: choose who takes over first");
        votes.open(world);
        votes.close(world);
        world.planNewTeams(dice);
        return advance(world);
    }

    // Founds one planned team with the user's details; ratings, specialties and any new organization are rolled
    public Team nameTeam(World world, PlannedTeam planned, TeamGenerator.TeamDetails details){
        requireStep(world, 4);
        Team team = teams.found(world, planned, details);
        if(world.player().isPresent())
            world.votes().payEntryFee(team.getId());
        return team;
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

    // 2.0, Organization mode: last season's calendars with the changes voted for. A series without a
    // usable one gets up to ten tracks it can race at.
    public Pause confirmVoted(World world){
        requireStep(world, 5);
        SeasonCalendars calendars = SeasonCalendars.of(world);
        for(Series s : world.allSeries()){
            if(s.isClass())
                continue;   // races where its host does
            boolean usable = !calendars.races(s.getId()).isEmpty() && calendars.races(s.getId()).stream().allMatch(r -> world.discipline(s.getId()).racesAt(world.track(r.trackId()).getDiscipline()));
            if(usable)
                continue;
            List<Long> suited = new java.util.ArrayList<>(world.tracks().stream().filter(t -> world.discipline(s.getId()).racesAt(t.getDiscipline())).map(io.rollingstart.Track::getId).toList());
            if(suited.isEmpty())
                throw new IllegalStateException("No track suits the " + s.getName() + "; add one first");
            for(int i = suited.size() - 1; i > 0; i--)
                java.util.Collections.swap(suited, i, dice.draw(i + 1));
            calendars.set(s, suited.subList(0, Math.min(10, suited.size())));
        }
        return calendars.confirm(world, this);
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

    // 2.1: last season's sprints and races with their own scoring (they go with the suggested calendars)
    public static Map<Long, Map<Integer, io.rollingstart.RaceFormat>> suggestedFormats(World world){
        if(world.upcomingCalendars().isPresent())
            return world.upcomingFormats();
        Season last = world.currentSeason().orElseThrow(() -> new IllegalStateException("No season has been played"));
        return Map.copyOf(last.getFormats());
    }

    // As confirmCalendars with names, with sprints and races with their own scoring (series ID to round to format)
    public Pause confirmCalendars(World world, Map<Long, List<Long>> calendars, Map<Long, Map<Integer, io.rollingstart.RaceLength>> raceLengths, Map<Long, List<Integer>> weekends,
                                  Map<Long, java.util.Set<Integer>> openToGuests, Map<Long, Map<Integer, String>> raceNames, Map<Long, Map<Integer, io.rollingstart.RaceFormat>> formats){
        requireStep(world, 5);
        world.setCalendars(calendars, raceLengths, weekends, openToGuests, formats);
        world.setRaceNames(raceNames);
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
