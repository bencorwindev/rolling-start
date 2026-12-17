package io.rollingstart.server;

import io.rollingstart.DiceRoller;
import io.rollingstart.Gender;
import io.rollingstart.ManagementStyle;
import io.rollingstart.Nationality;
import io.rollingstart.PlannedTeam;
import io.rollingstart.RandomDiceRoller;
import io.rollingstart.Rules;
import io.rollingstart.StartingMoney;
import io.rollingstart.World;
import io.rollingstart.engine.NameGenerator;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.PlayerEngine;
import io.rollingstart.engine.QuickStart;
import io.rollingstart.engine.TeamGenerator;
import io.rollingstart.engine.SeasonRunner;
import java.io.IOException;
import java.time.Year;
import java.util.Optional;

// The career being played and its save slot. Every change goes through the
// engines and World's public methods; the server only calls these.
public final class Game {
    private final SaveManager saves;
    private final NameGenerator names = new NameGenerator();
    private final DiceRoller dice = new RandomDiceRoller();
    private World world;
    private String saveName;

    public Game(SaveManager saves){
        this.saves = saves;
    }

    public enum Pause { NONE, SETUP, IN_SEASON, SEASON_OVER, TROUBLE, ADDITIONS, NEW_TEAMS, CALENDARS, RE_SIGNING, ACADEMY, MARKET, RESERVES, ENGINEERS, SPENDING }

    public Optional<World> world(){
        return Optional.ofNullable(world);
    }
    public World requireWorld(){
        if(world == null)
            throw new IllegalStateException("No career is open");
        return world;
    }
    public String saveName(){
        return saveName;
    }
    public SaveManager saves(){
        return saves;
    }

    public void quickStart(String name) throws IOException {
        String checked = SaveManager.checkName(name);
        if(saves.exists(checked))
            throw new IllegalArgumentException("A save called \"" + checked + "\" already exists");
        world = QuickStart.create(Rules.defaults(), Year.now().getValue(), dice, names);
        saveName = checked;
        autosave();
    }

    // An empty universe to build in the setup wizard
    public void newUniverse(String name, int firstYear) throws IOException {
        world = emptyUniverse(name, firstYear);
        saveName = SaveManager.checkName(name);
        autosave();
    }

    private World emptyUniverse(String name, int firstYear) throws IOException {
        String checked = SaveManager.checkName(name);
        if(saves.exists(checked))
            throw new IllegalArgumentException("A save called \"" + checked + "\" already exists");
        if(firstYear < 1900 || firstYear > 2500)
            throw new IllegalArgumentException("The first season must be between 1900 and 2500");
        return new World(Rules.defaults(), firstYear);
    }

    public DiceRoller dice(){
        return dice;
    }
    public NameGenerator names(){
        return names;
    }

    public void load(String name) throws IOException {
        world = open(name);
        saveName = SaveManager.checkName(name);
    }

    private World open(String name) throws IOException {
        World loaded = saves.load(name);
        // A season in progress from an older save gets its car numbers now
        if(!loaded.driversNeedingCarNumbers().isEmpty())
            new io.rollingstart.engine.CarNumberEngine(dice).assign(loaded);
        // 2.0: owners start now in an older save
        if(!loaded.drivers().isEmpty())
            new io.rollingstart.engine.OwnerEngine(dice, names).fillGaps(loaded);
        openVotes(loaded);
        return loaded;
    }
    // 2.0: a career that reached the votes some other way (an earlier test build, or just turned to Organization mode)
    void openVotes(World now){
        if(now.player().isPresent() && now.offseasonStep() == 4 && !now.newTeamsPlanned() && !io.rollingstart.engine.FinanceEngine.playerMustAct(now))
            new io.rollingstart.engine.VoteEngine(dice, names).open(now);
    }

    // ---------------------------------------------------------------- Organization mode (2.0)

    // Who the player wants to be
    public record NewOwner(String name, int age, Nationality nationality, Gender gender, ManagementStyle style, StartingMoney money){}

    // A new career as an owner, in a Quick Start (source null) or a copy of an existing save
    public void organizationMode(String name, String source, NewOwner owner) throws IOException {
        String checked = SaveManager.checkName(name);
        if(saves.exists(checked))
            throw new IllegalArgumentException("A save called \"" + checked + "\" already exists");
        World universe = source == null ? QuickStart.universe(Rules.defaults(), Year.now().getValue(), dice, names) : open(source);
        if(source == null)   // everyone below the top races the same car, so drivers decide there (Ben)
            universe.allSeries().stream().filter(x -> !x.isTopTier()).forEach(x -> universe.changeSpec(x.getId(), 0.0));
        if(source != null && universe.phase() == World.Phase.SETUP && universe.drivers().isEmpty())   // still being built
            universe.startBuildingPlayer(owner.name(), owner.age(), owner.nationality(), owner.gender(), owner.money(), owner.style());
        else
            universe.startPlayer(owner.name(), owner.age(), owner.nationality(), owner.gender(), PlayerEngine.startingMoney(universe, owner.money()), owner.style(), source == null);
        if(universe.phase() == World.Phase.OFFSEASON && !PlayerEngine.mayFoundNow(universe))   // past the point where teams join: on to the season
            runThrough(universe, runner().advance(universe));
        openVotes(universe);
        world = universe;
        saveName = checked;
        autosave();
    }

    // In a universe the player builds first: full building powers until the first season starts
    public void buildOrganizationMode(String name, int firstYear, NewOwner owner) throws IOException {
        World universe = emptyUniverse(name, firstYear);
        universe.startBuildingPlayer(owner.name(), owner.age(), owner.nationality(), owner.gender(), owner.money(), owner.style());
        world = universe;
        saveName = SaveManager.checkName(name);
        autosave();
    }

    public void found(long seriesId, String organization, String team, Nationality nationality) throws IOException {
        World now = requireWorld();
        new PlayerEngine(dice).found(now, seriesId, organization, team, nationality);
        if(now.phase() == World.Phase.SETUP && now.requirePlayer().isReadyMade())
            QuickStart.begin(now, dice, names);
        autosave();
    }

    // The rest of an offseason without a commissioner: new teams name themselves, and the
    // calendars stay as they are
    private void runThrough(World now, OffseasonRunner.Pause pause){
        OffseasonRunner runner = runner();
        TeamGenerator teams = new TeamGenerator(dice);
        while(pause != OffseasonRunner.Pause.SEASON_STARTED && OffseasonRunner.playerPause(now).isEmpty())   // some steps may wait for the owner
            pause = switch(pause){
                case NEW_TEAMS -> {
                    java.util.Set<Long> busy = new java.util.HashSet<>();
                    for(PlannedTeam planned : now.pendingNewTeams()){
                        TeamGenerator.TeamDetails details = teams.newTeamDetails(now, planned.seriesId(), names, busy);   // 2.1
                        details.organizationId().ifPresent(busy::add);
                        runner.nameTeam(now, planned, details);
                    }
                    yield runner.advance(now);
                }
                case CALENDARS -> runner.confirmVoted(now);
                default -> throw new IllegalStateException("The offseason is waiting for you");
            };
    }

    // Back to the main menu: saves the career, then closes it
    public void close() throws IOException {
        autosave();
        world = null;
        saveName = null;
    }

    public void autosave() throws IOException {
        if(world != null)
            saves.saveInBackground(world, saveName);   // 1.3.1: written in the background; see SaveManager
    }

    // Where the career stands, and so what the player can do next
    public Pause pause(){
        if(world == null)
            return Pause.NONE;
        if(world.phase() == World.Phase.SETUP)
            return Pause.SETUP;
        if(world.phase() == World.Phase.IN_SEASON)
            return world.completedRounds() < world.currentSeason().get().roundCount() ? Pause.IN_SEASON : Pause.SEASON_OVER;
        if(world.phase() == World.Phase.OFFSEASON){
            if(world.offseasonStep() == 4)
                return world.newTeamsPlanned() ? Pause.NEW_TEAMS : io.rollingstart.engine.FinanceEngine.playerMustAct(world) ? Pause.TROUBLE : Pause.ADDITIONS;
            if(world.offseasonStep() == 5)
                return Pause.CALENDARS;
            if(OffseasonRunner.playerPause(world).isPresent())
                return Pause.valueOf(OffseasonRunner.playerPause(world).get().name());
        }
        return Pause.NONE;
    }

    public void runRound() throws IOException {
        if(pause() != Pause.IN_SEASON)
            throw new IllegalStateException("There is no round to run");
        new SeasonRunner(dice).runRound(world);
        autosave();
    }

    // Runs the remaining rounds, closes the season and runs the offseason to its first pause
    public void finishSeason() throws IOException {
        if(world.phase() != World.Phase.IN_SEASON)
            throw new IllegalStateException("There is no season in progress");
        new SeasonRunner(dice).finishSeason(world);
        runner().advance(world);
        autosave();
    }

    public void finishAdditions() throws IOException {
        OffseasonRunner.Pause next = runner().finishAdditions(requireWorld());
        if(world.player().isPresent())
            runThrough(world, next);
        autosave();
    }

    // 2.0: the owner has decided what the offseason waited for
    // 2.1: also when what it waited for went away (the last academy member let go), so it can't stick
    public void carryOn() throws IOException {
        World now = requireWorld();
        boolean stranded = now.phase() == World.Phase.OFFSEASON && now.player().isPresent() && pause() == Pause.NONE;
        runThrough(now, stranded ? runner().advance(now) : runner().carryOn(now));
        autosave();
    }

    // 2.0: plays the driver market on until something in it concerns the owner, or it's over
    public void skipMarket() throws IOException {
        do
            runThrough(requireWorld(), runner().carryOn(world));
        while(pause() == Pause.MARKET && !io.rollingstart.engine.MarketRounds.fillingSeats(world) && world.driverMarket().filter(m -> m.approaches().isEmpty() && m.events().isEmpty()).isPresent());
        autosave();
    }

    // 2.0: who decides something; an offseason waiting for the owner there carries on with their staff
    public void runArea(io.rollingstart.StaffArea area, boolean themselves) throws IOException {
        boolean waiting = world.phase() == World.Phase.OFFSEASON && OffseasonRunner.playerPause(world).isPresent();
        requireWorld().runArea(area, themselves);
        if(area == io.rollingstart.StaffArea.VOTES && !themselves && pause() == Pause.ADDITIONS)
            new io.rollingstart.engine.VoteEngine(dice, names).close(world);
        if(waiting && OffseasonRunner.playerPause(world).isEmpty())
            runThrough(world, runner().advance(world));
        autosave();
    }

    public void advance() throws IOException {
        runner().advance(requireWorld());
        autosave();
    }

    public OffseasonRunner runner(){
        return new OffseasonRunner(dice, names);
    }
}
