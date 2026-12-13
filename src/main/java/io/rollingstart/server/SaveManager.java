package io.rollingstart.server;

import io.rollingstart.JsonWorldStore;
import io.rollingstart.World;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

// Named save slots in one folder; each slot is "<name>.rollingstart" plus its hash file.
//
// 1.3.1: autosaves are written in the background (saveInBackground). The snapshot is taken at
// once, on the caller's thread, so later changes to the world can't leak into it; a writer
// thread compresses and writes it. Only the newest snapshot waiting for each save is kept (it
// holds everything the older ones did). Every other operation here (loading, listing, saving,
// deleting, checking a name) first waits until the waiting snapshots are written, and so does
// flush, which the game calls before it closes. A write that fails is reported by the next call.
public final class SaveManager {
    static final String EXTENSION = ".rollingstart";
    static final String LEGACY_EXTENSION = ".racingsim";   // before the game was named
    private final Path folder;
    private final JsonWorldStore store = new JsonWorldStore();

    private final Object lock = new Object();
    private final Map<Path, byte[]> waiting = new LinkedHashMap<>();   // newest unwritten snapshot per file
    private boolean writing;                                          // the writer thread is running
    private IOException failure;                                      // the last write that failed, until reported

    public SaveManager(Path folder){
        this.folder = folder;
    }

    public static Path defaultFolder(){
        return Path.of(System.getProperty("user.home"), ".rolling-start", "saves");
    }

    // Where saves lived before the game was named
    public static Path legacyFolder(){
        return Path.of(System.getProperty("user.home"), ".racingsim", "saves");
    }

    // The first time the new folder is needed, copies saves from the old one (with their
    // hash files, under the new extension). The originals are left where they were.
    public int adoptLegacySaves(Path legacy) throws IOException {
        if(Files.exists(folder) || !Files.isDirectory(legacy))
            return 0;
        Files.createDirectories(folder);
        int copied = 0;
        try(Stream<Path> files = Files.list(legacy)){
            for(Path file : files.toList()){
                String fileName = file.getFileName().toString();
                if(!fileName.endsWith(LEGACY_EXTENSION))
                    continue;
                String name = fileName.substring(0, fileName.length() - LEGACY_EXTENSION.length());
                Path hash = file.resolveSibling(fileName + ".sha256");
                if(!Files.exists(hash))
                    continue;
                Files.copy(file, folder.resolve(name + EXTENSION));
                Files.copy(hash, folder.resolve(name + EXTENSION + ".sha256"));
                copied++;
            }
        }
        return copied;
    }

    public record SaveInfo(String name, long modifiedMillis){}

    public List<SaveInfo> list() throws IOException {
        flush();
        if(!Files.isDirectory(folder))
            return List.of();
        List<SaveInfo> saves = new ArrayList<>();
        try(Stream<Path> files = Files.list(folder)){
            for(Path file : files.toList()){
                String fileName = file.getFileName().toString();
                if(fileName.endsWith(EXTENSION))
                    saves.add(new SaveInfo(fileName.substring(0, fileName.length() - EXTENSION.length()), Files.getLastModifiedTime(file).toMillis()));
            }
        }
        saves.sort(Comparator.comparingLong(SaveInfo::modifiedMillis).reversed());
        return saves;
    }

    public void save(World world, String name) throws IOException {
        flush();
        Files.createDirectories(folder);
        store.save(world, file(name));
    }

    // 1.3.1: takes the snapshot now and writes it in the background (see above)
    public void saveInBackground(World world, String name) throws IOException {
        Path file = file(name);
        byte[] snapshot = store.snapshot(world);
        synchronized(lock){
            waiting.put(file, snapshot);
            if(!writing){
                writing = true;
                Thread writer = new Thread(this::writeWaiting, "autosave");
                writer.setDaemon(true);   // the shutdown hook waits for it (flush)
                writer.start();
            }
        }
        reportFailure();
    }

    // Waits until every waiting snapshot is written; throws if a write failed since the last report
    public void flush() throws IOException {
        synchronized(lock){
            while(writing){
                try{
                    lock.wait();
                }
                catch(InterruptedException e){
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while waiting for the autosave to finish", e);
                }
            }
        }
        reportFailure();
    }

    private void reportFailure() throws IOException {
        IOException failed;
        synchronized(lock){
            failed = failure;
            failure = null;
        }
        if(failed != null)
            throw new IOException("The autosave couldn't be written: " + failed.getMessage(), failed);
    }

    private void writeWaiting(){
        while(true){
            Path file;
            byte[] snapshot;
            synchronized(lock){
                Iterator<Map.Entry<Path, byte[]>> next = waiting.entrySet().iterator();
                if(!next.hasNext()){
                    writing = false;
                    lock.notifyAll();
                    return;
                }
                Map.Entry<Path, byte[]> entry = next.next();
                next.remove();
                file = entry.getKey();
                snapshot = entry.getValue();
            }
            try{
                Files.createDirectories(folder);
                store.write(snapshot, file);
            }
            catch(IOException | RuntimeException e){
                synchronized(lock){
                    failure = e instanceof IOException io ? io : new IOException(e.toString(), e);
                }
            }
        }
    }

    public World load(String name) throws IOException {
        flush();
        return store.load(file(name));
    }

    // Removes a save and its hash file (and any half-written temporary files); permanent
    public void delete(String name) throws IOException {
        flush();
        Path file = file(name);
        if(!Files.exists(file))
            throw new IllegalArgumentException("There's no save called \"" + name + "\"");
        Files.delete(file);
        for(String extra : new String[]{".sha256", ".tmp", ".sha256.tmp"})
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + extra));
    }

    public boolean exists(String name) throws IOException {
        flush();
        return Files.exists(file(name));
    }

    // Letters, digits, spaces, hyphens and underscores; 1 to 40 characters
    public static String checkName(String name){
        if(name == null || !name.matches("[A-Za-z0-9 _-]{1,40}") || name.isBlank())
            throw new IllegalArgumentException("Save names use letters, digits, spaces, hyphens and underscores (up to 40)");
        return name.trim();
    }

    private Path file(String name){
        return folder.resolve(checkName(name) + EXTENSION);
    }
}
