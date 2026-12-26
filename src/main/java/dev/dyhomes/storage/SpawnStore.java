package dev.dyhomes.storage;

import dev.dyhomes.model.SavedLocation;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

/** The server spawn set with /setspawn, and with spawn.per-world one spawn per world, in spawn.yml. */
public class SpawnStore {
    private final File file;
    private final Logger logger;
    private volatile SavedLocation spawn;
    /** Spawns per world, by lower-case world name. */
    private volatile Map<String, SavedLocation> worlds = Map.of();
    private volatile boolean locked;
    private final DeferredWriter writer;

    public SpawnStore(File dataFolder, Logger logger) {
        this(dataFolder, logger, null);
    }

    /** With an executor, spawn.yml is written off the calling thread; null writes at once. */
    public SpawnStore(File dataFolder, Logger logger, java.util.concurrent.Executor io) {
        this.file = new File(dataFolder, "spawn.yml");
        this.logger = logger;
        this.writer = io == null ? null : new DeferredWriter(file, logger, io);
        reload();
    }

    /** Writes a pending change now; called when the plugin stops. False when the file could not be written. */
    public boolean flush() {
        return writer == null || writer.flush();
    }

    /** Tries the file again when it could not be written; called once a minute. */
    public void retry() {
        if (writer != null) writer.retry();
    }

    public synchronized void reload() {
        if (!flush()) return; // The change in memory is newer than the file.
        try {
            YamlConfiguration data = YamlFiles.load(file);
            spawn = SavedLocation.read(data.getConfigurationSection("spawn"));
            Map<String, SavedLocation> loaded = new TreeMap<>();
            ConfigurationSection section = data.getConfigurationSection("worlds");
            if (section != null) for (String key : section.getKeys(false)) {
                SavedLocation location = SavedLocation.read(section.getConfigurationSection(key));
                if (location != null) loaded.put(location.world().toLowerCase(Locale.ROOT), location);
            }
            worlds = Map.copyOf(loaded);
            locked = false;
        } catch (Exception exception) {
            locked = true;
            logger.severe("Could not read spawn.yml; the spawn stays as it was until the file is fixed: " + exception.getMessage());
        }
    }

    /** The spawn set with /setspawn, or null. */
    public SavedLocation spawn() {
        return spawn;
    }

    /** The spawn of one world (spawn.per-world), or null. */
    public SavedLocation worldSpawn(String world) {
        return world == null ? null : worlds.get(world.toLowerCase(Locale.ROOT));
    }

    /** True when a spawn was set with /setspawn, for the server or for any world. */
    public boolean anySet() {
        return spawn != null || !worlds.isEmpty();
    }

    public synchronized void set(SavedLocation location) throws IOException {
        if (locked) throw new IOException("spawn.yml is unreadable");
        write(location, worlds);
        spawn = location;
    }

    /** Sets the spawn of the location's world. */
    public synchronized void setWorld(SavedLocation location) throws IOException {
        if (locked) throw new IOException("spawn.yml is unreadable");
        Map<String, SavedLocation> changed = new TreeMap<>(worlds);
        changed.put(location.world().toLowerCase(Locale.ROOT), location);
        write(spawn, changed);
        worlds = Map.copyOf(changed);
    }

    private void write(SavedLocation global, Map<String, SavedLocation> perWorld) throws IOException {
        // The locations never change and callers hand over a new map, so the text can be built in the background.
        Map<String, SavedLocation> snapshot = new TreeMap<>(perWorld);
        if (writer != null) writer.submit(() -> serialise(global, snapshot));
        else YamlFiles.write(serialise(global, snapshot), file);
    }

    private static String serialise(SavedLocation global, Map<String, SavedLocation> perWorld) {
        YamlConfiguration data = new YamlConfiguration();
        if (global != null) global.write(data.createSection("spawn"));
        for (Map.Entry<String, SavedLocation> entry : perWorld.entrySet())
            entry.getValue().write(data.createSection("worlds." + entry.getKey().replace('.', '_'))); // The world name is inside.
        return data.saveToString();
    }
}
