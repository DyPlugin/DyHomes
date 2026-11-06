package dev.dyhomes.storage;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Logger;

/** Saved language choices in players.yml. */
public class PlayerDataStore {
    private final File file;
    private final Logger logger;
    private final DeferredWriter writer;
    private YamlConfiguration data;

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
        writer.flush();
        try {
            data = YamlFiles.load(file);
        } catch (Exception exception) {
            if (data == null) throw new IllegalStateException("Could not load players.yml; refusing to overwrite data", exception);
            logger.warning("Could not reload players.yml; existing preferences retained: " + exception.getMessage());
        }
    }

    public synchronized String getLanguage(UUID uuid) {
        return data.getString("players." + uuid + ".language");
    }

    public synchronized void setLanguage(UUID uuid, String language) {
        if (language == null || language.equalsIgnoreCase("auto")) data.set("players." + uuid + ".language", null);
        else data.set("players." + uuid + ".language", language.toLowerCase(Locale.ROOT));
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

    private void save() {
        writer.submit(data.saveToString());
    }

    /** Writes a pending change now; called when the plugin stops. */
    public void flush() {
        writer.flush();
    }
}
