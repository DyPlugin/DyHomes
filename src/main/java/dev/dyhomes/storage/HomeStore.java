package dev.dyhomes.storage;

import dev.dyhomes.model.Home;
import dev.dyhomes.model.Names;
import dev.dyhomes.model.SavedLocation;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

/**
 * Homes in homes/&lt;uuid&gt;.yml, one file per player, loaded on login (or first use) and kept until the player leaves.
 * Each player's homes are kept sorted by name.
 * A file that cannot be read is never written over: its owner's homes stay read-only until it is fixed.
 * With an executor, files are written off the calling thread: quick changes in a row become one write, and a file
 * is always brought up to date before it is read again.
 */
public class HomeStore {
    private final File folder;
    private final Logger logger;
    private final Map<UUID, Map<String, Home>> cache = new ConcurrentHashMap<>();
    private final Set<UUID> unreadable = ConcurrentHashMap.newKeySet();
    private final Executor io;
    /** One writer per player whose file was changed; kept so a pending write is never read past. */
    private final Map<UUID, DeferredWriter> writers = new ConcurrentHashMap<>();

    public HomeStore(File dataFolder, Logger logger) {
        this(dataFolder, logger, null);
    }

    /** With an executor, homes files are written and offline players' files read off the calling thread. */
    public HomeStore(File dataFolder, Logger logger, Executor io) {
        this.folder = new File(dataFolder, "homes");
        this.logger = logger;
        this.io = io;
    }

    /** True when the player's homes are in memory, so reading them needs no disk access. */
    public boolean cached(UUID owner) {
        return cache.containsKey(owner);
    }

    /**
     * A player's homes like {@link #peek(UUID)}, read off the calling thread when they are not in memory. Completes
     * at once for players whose homes are in memory, or when no executor was given.
     */
    public CompletableFuture<List<Home>> peekAsync(UUID owner) {
        if (io == null || cache.containsKey(owner)) return CompletableFuture.completedFuture(peek(owner));
        return CompletableFuture.supplyAsync(() -> peek(owner), io);
    }

    /** Writes every pending change now; called when the plugin stops. False when a file could not be written. */
    public boolean flush() {
        boolean saved = true;
        for (DeferredWriter writer : writers.values()) saved &= writer.flush();
        return saved;
    }

    /** Tries files again that could not be written; called once a minute. */
    public void retry() {
        for (DeferredWriter writer : writers.values()) writer.retry();
    }

    /** A player's homes sorted by name. Homes are kept sorted, so this is a plain copy. */
    public List<Home> homes(UUID owner) {
        Map<String, Home> homes = loaded(owner);
        synchronized (homes) {
            return new ArrayList<>(homes.values());
        }
    }

    /** A player's homes without keeping them in memory afterwards; for offline players and bulk reads. */
    public List<Home> peek(UUID owner) {
        Map<String, Home> cached = cache.get(owner);
        if (cached != null) return homes(owner);
        Map<String, Home> read = read(owner);
        return read == null ? new ArrayList<>() : new ArrayList<>(read.values());
    }

    /**
     * Reads a player's homes into memory ahead of time, so the first /home does not read the disk on the server
     * thread. Called off the server thread while the player is logging in.
     */
    public void preload(UUID owner) {
        loaded(owner);
    }

    /**
     * Renames a home and writes the file; the renamed home is returned, or null when there is no such home.
     * Fails when another home already has the new name. Nothing changes if writing fails.
     */
    public Home rename(UUID owner, String name, String newName) throws IOException {
        Map<String, Home> homes = loaded(owner);
        synchronized (homes) {
            if (unreadable.contains(owner)) throw new IOException("homes file for " + owner + " is unreadable");
            Home previous = homes.get(Names.key(name));
            if (previous == null) return null;
            Home renamed = previous.withName(newName);
            if (!renamed.key().equals(previous.key()) && homes.containsKey(renamed.key()))
                throw new IllegalArgumentException("a home named " + newName + " already exists");
            homes.remove(previous.key());
            homes.put(renamed.key(), renamed);
            try {
                write(owner, homes);
            } catch (IOException failure) {
                homes.remove(renamed.key());
                homes.put(previous.key(), previous);
                throw failure;
            }
            return renamed;
        }
    }

    public Optional<Home> home(UUID owner, String name) {
        Map<String, Home> homes = loaded(owner);
        synchronized (homes) {
            return Optional.ofNullable(homes.get(Names.key(name)));
        }
    }

    public int count(UUID owner) {
        Map<String, Home> homes = loaded(owner);
        synchronized (homes) {
            return homes.size();
        }
    }

    /** True when the player's file could not be read and their homes must not be changed. */
    public boolean locked(UUID owner) {
        loaded(owner);
        return unreadable.contains(owner);
    }

    /** Adds or moves a home and writes the file; the previous home is returned. Nothing changes if writing fails. */
    public Home put(Home home) throws IOException {
        Map<String, Home> homes = loaded(home.owner());
        synchronized (homes) {
            if (unreadable.contains(home.owner())) throw new IOException("homes file for " + home.owner() + " is unreadable");
            Home previous = homes.put(home.key(), home);
            try {
                write(home.owner(), homes);
            } catch (IOException failure) {
                if (previous == null) homes.remove(home.key());
                else homes.put(home.key(), previous);
                throw failure;
            }
            return previous;
        }
    }

    /** Removes a home and writes the file; null when there was no such home. */
    public Home remove(UUID owner, String name) throws IOException {
        Map<String, Home> homes = loaded(owner);
        synchronized (homes) {
            if (unreadable.contains(owner)) throw new IOException("homes file for " + owner + " is unreadable");
            Home removed = homes.remove(Names.key(name));
            if (removed == null) return null;
            try {
                write(owner, homes);
            } catch (IOException failure) {
                homes.put(removed.key(), removed);
                throw failure;
            }
            return removed;
        }
    }

    public void unload(UUID owner) {
        cache.remove(owner);
        unreadable.remove(owner);
    }

    public void clearCache() {
        cache.clear();
        unreadable.clear();
    }

    /** Players with a homes file, for admin listings and placeholders of offline players. */
    public List<UUID> owners() {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        List<UUID> owners = new ArrayList<>();
        if (files != null) for (File file : files) {
            try {
                owners.add(UUID.fromString(file.getName().substring(0, file.getName().length() - 4)));
            } catch (IllegalArgumentException ignored) {
                // Not a homes file.
            }
        }
        return owners;
    }

    private Map<String, Home> loaded(UUID owner) {
        return cache.computeIfAbsent(owner, key -> {
            Map<String, Home> homes = read(key);
            if (homes != null) return homes;
            unreadable.add(key);
            return new TreeMap<>();
        });
    }

    /** The player's homes, or null when the file exists but cannot be read. */
    private Map<String, Home> read(UUID owner) {
        Map<String, Home> homes = new TreeMap<>();
        File file = file(owner);
        DeferredWriter writer = writers.get(owner);
        try {
            YamlConfiguration data = writer == null ? YamlFiles.load(file) : writer.read();
            ConfigurationSection section = data.getConfigurationSection("homes");
            if (section != null) for (String key : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(key);
                SavedLocation location = SavedLocation.read(entry);
                String name = entry == null ? null : entry.getString("name", key);
                if (location == null || !Names.valid(name)) {
                    logger.warning("Skipping invalid home '" + key + "' in " + file.getName());
                    continue;
                }
                homes.put(Names.key(name), new Home(owner, name, location, entry.getLong("created", 0L),
                        entry.getBoolean("public", false), entry.getString("description"), invited(entry)));
            }
        } catch (Exception exception) {
            logger.severe("Could not read " + file.getPath() + "; these homes stay read-only until the file is fixed: "
                    + exception.getMessage());
            return null;
        }
        return homes;
    }

    private void write(UUID owner, Map<String, Home> homes) throws IOException {
        File file = file(owner);
        if (io != null) {
            // Homes never change once created, so a copy of the list is all the background write needs.
            List<Home> snapshot = List.copyOf(homes.values());
            writers.computeIfAbsent(owner, key -> new DeferredWriter(file, logger, io))
                    .submit(() -> snapshot.isEmpty() ? null : serialise(snapshot));
            return;
        }
        if (homes.isEmpty()) {
            java.nio.file.Files.deleteIfExists(file.toPath());
            return;
        }
        YamlFiles.write(serialise(homes.values()), file);
    }

    private static String serialise(java.util.Collection<Home> homes) {
        YamlConfiguration data = new YamlConfiguration();
        for (Home home : homes) {
            ConfigurationSection entry = data.createSection("homes." + home.key());
            entry.set("name", home.name());
            entry.set("created", home.createdAt());
            entry.set("public", home.publicHome() ? true : null);
            entry.set("description", home.description());
            entry.set("invited", home.invited().isEmpty() ? null
                    : home.invited().stream().map(UUID::toString).sorted().toList());
            home.location().write(entry);
        }
        return data.saveToString();
    }

    private static Set<UUID> invited(ConfigurationSection entry) {
        Set<UUID> invited = new HashSet<>();
        for (String value : entry.getStringList("invited")) {
            try {
                invited.add(UUID.fromString(value.trim()));
            } catch (IllegalArgumentException ignored) {
                // Not a player id; skipped.
            }
        }
        return invited;
    }

    private File file(UUID owner) {
        return new File(folder, owner + ".yml");
    }
}
