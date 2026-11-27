package io.rollingstart;

import java.io.IOException;
import java.nio.file.Path;

// Saves and loads whole worlds. JsonWorldStore is the first implementation; a
// database-backed one can replace it without other code changing.
public interface WorldStore {
    void save(World world, Path file) throws IOException;

    // Throws SaveRejectedException for a save that is edited, damaged, inconsistent or from a newer version
    World load(Path file) throws IOException;
}
