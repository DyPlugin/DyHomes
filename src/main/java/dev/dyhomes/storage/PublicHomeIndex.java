package dev.dyhomes.storage;

import dev.dyhomes.model.Home;
import dev.dyhomes.model.Names;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Which homes are public, in public-homes.yml, so /phomes can list them without reading every player's file.
 * The homes files stay the source of truth: a home is only visited after its owner's file confirms it is public.
 */
public class PublicHomeIndex {
    /** One public home: its owner, the owner's name when it was shared, and the home name. */
    public record Entry(UUID owner, String ownerName, String home) {
        public String key() {
            return owner + ":" + Names.key(home);
        }
    }

    private final File file;
    private final Logger logger;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final DeferredWriter writer;
    /** The sorted list handed out by {@link #entries()}; rebuilt only after a change. */
    private List<Entry> sorted;
    private boolean loaded;

    public PublicHomeIndex(File dataFolder, Logger logger) {
        this(dataFolder, logger, null);
    }

    /** With an executor, public-homes.yml is written off the calling thread; null writes at once. */
    public PublicHomeIndex(File dataFolder, Logger logger, java.util.concurrent.Executor io) {
        this.file = new File(dataFolder, "public-homes.yml");
        this.logger = logger;
        this.writer = new DeferredWriter(file, logger, io);
        reload();
    }

    public synchronized void reload() {
        if (!writer.flush()) return; // The change in memory is newer than the file.
        entries.clear();
        sorted = null;
        loaded = file.exists();
        try {
            ConfigurationSection section = YamlFiles.load(file).getConfigurationSection("homes");
            if (section != null) for (String key : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(key);
                if (entry == null) continue;
                try {
                    Entry value = new Entry(UUID.fromString(entry.getString("owner", "")), entry.getString("owner-name", "?"),
                            entry.getString("home", ""));
                    if (Names.valid(value.home())) entries.put(value.key(), value);
                } catch (IllegalArgumentException invalid) {
                    logger.warning("Skipping invalid public home '" + key + "' in public-homes.yml");
                }
            }
        } catch (Exception exception) {
            logger.warning("Could not read public-homes.yml; it will be rebuilt: " + exception.getMessage());
            loaded = false;
        }
    }

    /** False before the first save, for example right after upgrading from 1.0.0-BETA. */
    public synchronized boolean loaded() {
        return loaded;
    }

    /** Every public home sorted by owner and home name; an unmodifiable list shared until the next change. */
    public synchronized List<Entry> entries() {
        if (sorted == null) {
            List<Entry> list = new ArrayList<>(entries.values());
            list.sort(Comparator.comparing((Entry entry) -> entry.ownerName().toLowerCase(java.util.Locale.ROOT))
                    .thenComparing(entry -> Names.key(entry.home())));
            sorted = List.copyOf(list);
        }
        return sorted;
    }

    /** Records whether a home is public; non-public or deleted homes are removed. */
    public synchronized void update(Home home, String ownerName, boolean exists) {
        String key = home.owner() + ":" + home.key();
        boolean changed;
        if (exists && home.publicHome()) {
            Entry previous = entries.put(key, new Entry(home.owner(), ownerName, home.name()));
            changed = previous == null || !previous.ownerName().equals(ownerName) || !previous.home().equals(home.name());
        } else {
            changed = entries.remove(key) != null;
        }
        if (changed) save();
    }

    /** Adds many public homes with a single write, used by the import. */
    public synchronized void addAll(List<Entry> added) {
        if (added.isEmpty()) return;
        for (Entry entry : added) entries.put(entry.key(), entry);
        save();
    }

    /** Replaces the whole index, used when it is rebuilt from the homes files. */
    public synchronized void replace(List<Entry> rebuilt) {
        entries.clear();
        for (Entry entry : rebuilt) entries.put(entry.key(), entry);
        save();
    }

    private void save() {
        sorted = null;
        // A copy of the entries is enough here; the file's text is built in the background.
        List<Entry> snapshot = List.copyOf(entries.values());
        writer.submit(() -> serialise(snapshot));
        loaded = true;
    }

    private static String serialise(List<Entry> entries) {
        YamlConfiguration data = new YamlConfiguration();
        data.createSection("homes");
        int i = 0;
        for (Entry entry : entries) {
            ConfigurationSection section = data.createSection("homes." + i++);
            section.set("owner", entry.owner().toString());
            section.set("owner-name", entry.ownerName());
            section.set("home", entry.home());
        }
        return data.saveToString();
    }

    /** Writes a pending change now; called when the plugin stops. False when the file could not be written. */
    public boolean flush() {
        return writer.flush();
    }

    /** Tries the file again when it could not be written; called once a minute. */
    public void retry() {
        writer.retry();
    }
}
