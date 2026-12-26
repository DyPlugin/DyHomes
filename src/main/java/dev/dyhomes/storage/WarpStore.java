package dev.dyhomes.storage;

import dev.dyhomes.model.Names;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.model.Warp;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Warps in warps.yml. Like homes, an unreadable file keeps the running warps and is never written over.
 * Each warp may have a category, a price and a permission node, set in the file.
 */
public class WarpStore {
    private final File file;
    private final Logger logger;
    private Map<String, Warp> warps = new LinkedHashMap<>();
    /** The sorted list handed out by {@link #warps()}; rebuilt only after a change, not on every call. */
    private List<Warp> sorted;
    private boolean locked;
    private final DeferredWriter writer;

    public WarpStore(File dataFolder, Logger logger) {
        this(dataFolder, logger, null);
    }

    /** With an executor, warps.yml is written off the calling thread; null writes at once. */
    public WarpStore(File dataFolder, Logger logger, java.util.concurrent.Executor io) {
        this.file = new File(dataFolder, "warps.yml");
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
        sorted = null;
        Map<String, Warp> loaded = new LinkedHashMap<>();
        try {
            YamlConfiguration data = YamlFiles.load(file);
            ConfigurationSection section = data.getConfigurationSection("warps");
            if (section != null) for (String key : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(key);
                SavedLocation location = SavedLocation.read(entry);
                String name = entry == null ? null : entry.getString("name", key);
                if (location == null || !Names.valid(name)) {
                    logger.warning("Skipping invalid warp '" + key + "' in warps.yml");
                    continue;
                }
                UUID creator = null;
                try {
                    String value = entry.getString("creator");
                    if (value != null) creator = UUID.fromString(value);
                } catch (IllegalArgumentException ignored) {
                    // Unknown creator; the warp still works.
                }
                Double price = entry.isSet("price") && entry.get("price") instanceof Number number ? number.doubleValue() : null;
                if (entry.isSet("price") && price == null) logger.warning("Ignoring the price of warp '" + key + "' in warps.yml: not a number");
                loaded.put(Names.key(name), new Warp(name, location, creator, entry.getLong("created", 0L),
                        entry.getString("category"), price, entry.getString("permission")));
            }
            warps = loaded;
            locked = false;
        } catch (Exception exception) {
            locked = true;
            logger.severe("Could not read warps.yml; warps stay read-only until the file is fixed: " + exception.getMessage());
        }
    }

    /** Every warp sorted by name; an unmodifiable list shared until the next change. */
    public synchronized List<Warp> warps() {
        if (sorted == null) {
            List<Warp> list = new ArrayList<>(warps.values());
            list.sort(Comparator.comparing(Warp::key));
            sorted = List.copyOf(list);
        }
        return sorted;
    }

    /** Categories of the warps, sorted, each once (spelling of the first warp found). */
    public synchronized List<String> categories() {
        Map<String, String> categories = new java.util.TreeMap<>();
        for (Warp warp : warps.values()) if (warp.category() != null) categories.putIfAbsent(warp.categoryKey(), warp.category());
        return new ArrayList<>(categories.values());
    }

    public synchronized Optional<Warp> warp(String name) {
        return Optional.ofNullable(warps.get(Names.key(name)));
    }

    public synchronized boolean locked() {
        return locked;
    }

    public synchronized Warp put(Warp warp) throws IOException {
        if (locked) throw new IOException("warps.yml is unreadable");
        Warp previous = warps.put(warp.key(), warp);
        try {
            write();
        } catch (IOException failure) {
            if (previous == null) warps.remove(warp.key());
            else warps.put(warp.key(), previous);
            sorted = null;
            throw failure;
        }
        return previous;
    }

    public synchronized Warp remove(String name) throws IOException {
        if (locked) throw new IOException("warps.yml is unreadable");
        Warp removed = warps.remove(Names.key(name));
        if (removed == null) return null;
        try {
            write();
        } catch (IOException failure) {
            warps.put(removed.key(), removed);
            sorted = null;
            throw failure;
        }
        return removed;
    }

    private void write() throws IOException {
        sorted = null;
        // Warps never change once created, so a copy of the list is all the background write needs.
        List<Warp> snapshot = List.copyOf(warps.values());
        if (writer != null) writer.submit(() -> serialise(snapshot));
        else YamlFiles.write(serialise(snapshot), file);
    }

    private static String serialise(List<Warp> warps) {
        YamlConfiguration data = new YamlConfiguration();
        data.createSection("warps");
        for (Warp warp : warps) {
            ConfigurationSection entry = data.createSection("warps." + warp.key());
            entry.set("name", warp.name());
            entry.set("creator", warp.creator() == null ? null : warp.creator().toString());
            entry.set("created", warp.createdAt());
            entry.set("category", warp.category());
            entry.set("price", warp.price());
            entry.set("permission", warp.permission());
            warp.location().write(entry);
        }
        return data.saveToString();
    }
}
