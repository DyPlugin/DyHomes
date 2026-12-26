package dev.dyhomes.storage;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Logger;

/** Saved language choices and teleport request preferences in players.yml. */
public class PlayerDataStore {
    private final File file;
    private final Logger logger;
    private final DeferredWriter writer;
    private YamlConfiguration data;
    /**
     * Saved languages, read on every message a player gets; looked up once per player instead of walking the YAML
     * tree each time. An empty string means no saved choice.
     */
    private final java.util.Map<UUID, String> languages = new java.util.concurrent.ConcurrentHashMap<>();

    public PlayerDataStore(File dataFolder, Logger logger) {
        this(dataFolder, logger, null);
    }

    /** With an executor, players.yml is written off the calling thread; null writes at once. */
    public PlayerDataStore(File dataFolder, Logger logger, java.util.concurrent.Executor io) {
        this.file = new File(dataFolder, "players.yml");
        this.logger = logger;
        this.writer = new DeferredWriter(file, logger, io);
        reload();
    }

    public synchronized void reload() {
        if (!writer.flush()) return; // The change in memory is newer than the file.
        languages.clear();
        try {
            data = YamlFiles.load(file);
        } catch (Exception exception) {
            if (data == null) throw new IllegalStateException("Could not load players.yml; refusing to overwrite data", exception);
            logger.warning("Could not reload players.yml; existing preferences retained: " + exception.getMessage());
        }
    }

    public String getLanguage(UUID uuid) {
        String cached = languages.get(uuid);
        if (cached == null) {
            synchronized (this) {
                cached = data.getString("players." + uuid + ".language");
                if (cached == null) cached = "";
                languages.put(uuid, cached);
            }
        }
        return cached.isEmpty() ? null : cached;
    }

    public synchronized void setLanguage(UUID uuid, String language) {
        if (language == null || language.equalsIgnoreCase("auto")) data.set("players." + uuid + ".language", null);
        else data.set("players." + uuid + ".language", language.toLowerCase(Locale.ROOT));
        languages.remove(uuid);
        save();
    }

    /** Forgets the cached language of a player who left; the saved choice stays in players.yml. */
    public void forget(UUID uuid) {
        languages.remove(uuid);
    }

    /** True when the player turned on /tpauto: their incoming requests are accepted at once. */
    public synchronized boolean tpaAuto(UUID uuid) {
        return data.getBoolean("players." + uuid + ".tpa-auto", false);
    }

    public synchronized void setTpaAuto(UUID uuid, boolean auto) {
        data.set("players." + uuid + ".tpa-auto", auto ? true : null);
        save();
    }

    /** False when the player turned incoming /tpa requests off with /tpatoggle. */
    public synchronized boolean tpaAccepting(UUID uuid) {
        return !data.getBoolean("players." + uuid + ".tpa-off", false);
    }

    public synchronized void setTpaAccepting(UUID uuid, boolean accepting) {
        data.set("players." + uuid + ".tpa-off", accepting ? null : true);
        save();
    }

    /** The file holds every player, so its text is built in the background instead of on each change. */
    private void save() {
        writer.submit(() -> {
            synchronized (this) {
                return data.saveToString();
            }
        });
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
