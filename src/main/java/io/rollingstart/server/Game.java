package io.rollingstart.server;

import io.rollingstart.DiceRoller;
import io.rollingstart.RandomDiceRoller;
import io.rollingstart.Rules;
import io.rollingstart.World;
import io.rollingstart.engine.NameGenerator;
import io.rollingstart.engine.OffseasonRunner;
import io.rollingstart.engine.QuickStart;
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

    public enum Pause { NONE, SETUP, IN_SEASON, SEASON_OVER, ADDITIONS, NEW_TEAMS, CALENDARS }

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
        String checked = SaveManager.checkName(name);
        if(saves.exists(checked))
            throw new IllegalArgumentException("A save called \"" + checked + "\" already exists");
        if(firstYear < 1900 || firstYear > 2500)
            throw new IllegalArgumentException("The first season must be between 1900 and 2500");
        world = new World(Rules.defaults(), firstYear);
        saveName = checked;
        autosave();
    }

    public DiceRoller dice(){
        return dice;
    }
    public NameGenerator names(){
        return names;
    }

    public void load(String name) throws IOException {
        World loaded = saves.load(name);
        // A season in progress from an older save gets its car numbers now
        if(!loaded.driversNeedingCarNumbers().isEmpty())
            new io.rollingstart.engine.CarNumberEngine(dice).assign(loaded);
        world = loaded;
        saveName = SaveManager.checkName(name);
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
                return world.newTeamsPlanned() ? Pause.NEW_TEAMS : Pause.ADDITIONS;
            if(world.offseasonStep() == 5)
                return Pause.CALENDARS;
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
        runner().finishAdditions(requireWorld());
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
