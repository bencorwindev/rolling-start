package io.rollingstart.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.rollingstart.Rules;
import io.rollingstart.Track;
import io.rollingstart.World;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// 1.3.1: autosaves are written in the background. The snapshot is taken when the save is asked
// for; everything else waits for the writes; a write that fails is reported, not lost.
public class BackgroundSaveTest {
    @TempDir Path dir;

    // A universe being set up (tracks can be renamed then), with two tracks
    private static World world(){
        World world = new World(Rules.defaults(), 2026);
        world.addTrack("Lakeside", io.rollingstart.Nationality.CAN, io.rollingstart.TrackType.ROAD, 5_000);
        world.addTrack("Bowl", io.rollingstart.Nationality.USA, io.rollingstart.TrackType.OVAL, 2_500);
        return world;
    }

    private static Track firstTrack(World world){
        return world.tracks().iterator().next();
    }

    @Test void loadingWaitsForTheWrite() throws IOException {
        SaveManager saves = new SaveManager(dir.resolve("saves"));
        World world = world();
        saves.saveInBackground(world, "Career");
        assertTrue(saves.exists("Career"));
        assertEquals(firstTrack(world).getName(), firstTrack(saves.load("Career")).getName());
        assertEquals(1, saves.list().size());
    }

    @Test void theSaveHoldsTheWorldAsItWasWhenAskedFor() throws IOException {
        SaveManager saves = new SaveManager(dir.resolve("saves"));
        World world = world();
        String before = firstTrack(world).getName();
        saves.saveInBackground(world, "Career");
        world.renameTrack(firstTrack(world).getId(), "Renamed after the save");
        saves.flush();
        assertEquals(before, firstTrack(saves.load("Career")).getName());
    }

    @Test void theNewestSnapshotIsTheOneKept() throws IOException {
        SaveManager saves = new SaveManager(dir.resolve("saves"));
        World world = world();
        for(int i = 1; i <= 5; i++){
            world.renameTrack(firstTrack(world).getId(), "Name " + i);
            saves.saveInBackground(world, "Career");
        }
        assertEquals("Name 5", firstTrack(saves.load("Career")).getName());
    }

    @Test void aFailedWriteIsReportedOnce() throws IOException {
        Path notAFolder = dir.resolve("saves");
        Files.writeString(notAFolder, "a file where the folder should be");
        SaveManager saves = new SaveManager(notAFolder);
        saves.saveInBackground(world(), "Career");
        IOException e = assertThrows(IOException.class, saves::flush);
        assertTrue(e.getMessage().startsWith("The autosave couldn't be written"), e.getMessage());
        saves.flush();   // reported; nothing waiting
    }

    @Test void anOrdinarySaveWaitsForBackgroundOnes() throws IOException {
        SaveManager saves = new SaveManager(dir.resolve("saves"));
        World world = world();
        saves.saveInBackground(world, "Career");
        world.renameTrack(firstTrack(world).getId(), "Saved directly");
        saves.save(world, "Career");   // must not be overwritten by the older background snapshot
        assertEquals("Saved directly", firstTrack(saves.load("Career")).getName());
    }
}
