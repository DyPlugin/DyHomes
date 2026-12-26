package dev.dyhomes.storage;

import dev.dyhomes.model.SavedLocation;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

/**
 * Where /back leads for players who left (back.keep-after-quit), in back/&lt;uuid&gt;.yml: one small file per player, so
 * a player leaving never rewrites the positions of everyone else.
 */
public class BackStore {
    private final File folder;
    private final Logger logger;
    private final Executor io;
    private final Map<UUID, DeferredWriter> writers = new ConcurrentHashMap<>();

    /** With an executor, files are written off the calling thread; null writes at once. */
    public BackStore(File dataFolder, Logger logger, Executor io) {
        this.folder = new File(dataFolder, "back");
        this.logger = logger;
        this.io = io;
    }

    /** The saved position, or null. Reads the disk, so it is called while the player logs in. */
    public SavedLocation load(UUID player) {
        DeferredWriter writer = writers.get(player);
        try {
            return SavedLocation.read(writer == null ? YamlFiles.load(file(player)) : writer.read());
        } catch (Exception exception) {
            logger.warning("Could not read " + file(player).getPath() + "; /back starts empty for this player: " + exception.getMessage());
            return null;
        }
    }

    public void save(UUID player, SavedLocation location) {
        writers.computeIfAbsent(player, id -> new DeferredWriter(file(id), logger, io)).submit(() -> {
            YamlConfiguration data = new YamlConfiguration();
            location.write(data);
            return data.saveToString();
        });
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

    private File file(UUID player) {
        return new File(folder, player + ".yml");
    }
}
