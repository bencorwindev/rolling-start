package io.rollingstart;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

// A save is two files: the world as GZIP-compressed JSON, and beside it
// "<file>.sha256" holding the SHA-256 hash of those compressed bytes. A missing
// or mismatched hash means the save was edited or damaged, and it is refused.
// (The hash catches damage and casual edits; anyone can recompute it, so it is
// not anti-cheat.)
//
// Saving writes both files under temporary names first, then moves the data and
// then the hash into place, so a crash never leaves a broken save. If a crash
// lands between the two moves, the next load finds the new hash waiting under its
// temporary name and finishes the job.
public final class JsonWorldStore implements WorldStore {
    static final String HASH_SUFFIX = ".sha256";
    static final String TEMP_SUFFIX = ".tmp";

    private final Gson gson = new GsonBuilder().disableHtmlEscaping().registerTypeAdapterFactory(new RaceEntryRows()).create();   // 1.3.1: entries as rows

    @Override
    public void save(World world, Path file) throws IOException {
        if(file == null)
            throw new IllegalArgumentException("World and file must not be null");
        write(snapshot(world), file);
    }

    // 1.3.1: the world as it is now, as save data. Taken while nothing else changes the world;
    // the result is independent of it, so write can run on another thread.
    public byte[] snapshot(World world){
        if(world == null)
            throw new IllegalArgumentException("World and file must not be null");
        return gson.toJson(world.toSave()).getBytes(StandardCharsets.UTF_8);
    }

    // Compresses a snapshot and writes it with its hash, each to a temporary file first and then
    // moved into place, so an interrupted write leaves the previous save whole
    public void write(byte[] snapshot, Path file) throws IOException {
        if(snapshot == null || file == null)
            throw new IllegalArgumentException("Snapshot and file must not be null");
        byte[] data = gzip(snapshot);
        Path hashFile = hashFileFor(file);
        Path dataTemp = tempFor(file);
        Path hashTemp = tempFor(hashFile);
        Files.write(dataTemp, data);
        Files.writeString(hashTemp, sha256(data) + "\n");
        move(dataTemp, file);
        move(hashTemp, hashFile);
    }

    @Override
    public World load(Path file) throws IOException {
        if(file == null)
            throw new IllegalArgumentException("File must not be null");
        if(!Files.exists(file))
            throw new NoSuchFileException(file.toString());
        byte[] data = Files.readAllBytes(file);
        String actual = sha256(data);
        Path hashFile = hashFileFor(file);
        Path hashTemp = tempFor(hashFile);
        if(Files.exists(hashTemp) && readHash(hashTemp).equals(actual))
            move(hashTemp, hashFile);   // finish a save interrupted between its two moves
        if(!Files.exists(hashFile))
            throw new SaveRejectedException("This save has no hash file (" + hashFile.getFileName() + "), so it can't be checked and won't load");
        if(!readHash(hashFile).equals(actual))
            throw new SaveRejectedException("This save was edited or damaged and can't be loaded");

        JsonObject root;
        try{
            root = JsonParser.parseString(new String(gunzip(data), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        catch(IOException | RuntimeException e){
            throw new SaveRejectedException("This save is damaged and can't be read", e);
        }
        JsonElement format = root.get("format");
        int version = format == null || !format.isJsonPrimitive() ? 0 : format.getAsInt();
        if(version > WorldSave.FORMAT)
            throw new SaveRejectedException("This save was made by a newer version of the game");
        if(version < 1)
            throw new SaveRejectedException("This save has an unknown format");
        try{
            SaveUpgrades.upgrade(root, gson);
            return World.restore(gson.fromJson(root, WorldSave.class));
        }
        catch(RuntimeException e){
            throw new SaveRejectedException("This save is inconsistent and can't be loaded: " + e.getMessage(), e);
        }
    }

    static Path hashFileFor(Path file){
        return file.resolveSibling(file.getFileName() + HASH_SUFFIX);
    }

    static Path tempFor(Path file){
        return file.resolveSibling(file.getFileName() + TEMP_SUFFIX);
    }

    private static String readHash(Path hashFile) throws IOException {
        return Files.readString(hashFile).trim();
    }

    private static void move(Path from, Path to) throws IOException {
        try{
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch(AtomicMoveNotSupportedException e){
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String sha256(byte[] data){
        try{
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        }
        catch(NoSuchAlgorithmException e){
            throw new IllegalStateException("SHA-256 is unavailable", e);   // every Java runtime has it
        }
    }

    static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try(OutputStream out = new GZIPOutputStream(bytes)){
            out.write(data);
        }
        return bytes.toByteArray();
    }

    static byte[] gunzip(byte[] data) throws IOException {
        try(InputStream in = new GZIPInputStream(new ByteArrayInputStream(data))){
            return in.readAllBytes();
        }
    }
}
