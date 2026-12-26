package dev.dyhomes.teleport;

import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.storage.BackStore;
import org.bukkit.Location;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Where /back leads: the place a player last teleported away from or died. Kept in memory and cleared when the player
 * leaves; with back.keep-after-quit it is saved then, and read again while they log in.
 */
public class BackService {
    /** Teleports shorter than this, in blocks, are treated as small corrections and not remembered. */
    private static final double MIN_DISTANCE = 4.0D;

    private final Supplier<FileConfiguration> config;
    /** Positions of players who left, or null when they are never saved. */
    private final BackStore store;
    private final Map<UUID, SavedLocation> last = new ConcurrentHashMap<>();
    /** What is already in the store, so an unchanged position is not written again. */
    private final Map<UUID, SavedLocation> saved = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> ignored = ConcurrentHashMap.newKeySet();
    /** Settings read on every teleport and death; cached by {@link #reload()} instead of read from config.yml each time. */
    private volatile boolean onTeleport = true, onDeath = true, keep;
    private volatile java.util.Set<String> disabledWorlds = java.util.Set.of();

    public BackService(Supplier<FileConfiguration> config) {
        this(config, null);
    }

    public BackService(Supplier<FileConfiguration> config, BackStore store) {
        this.config = config;
        this.store = store;
        reload();
    }

    public void reload() {
        FileConfiguration settings = config.get();
        boolean enabled = settings.getBoolean("back.enabled", true);
        onTeleport = enabled && settings.getBoolean("back.on-teleport", true);
        onDeath = enabled && settings.getBoolean("back.on-death", true);
        keep = enabled && store != null && settings.getBoolean("back.keep-after-quit", false);
        java.util.Set<String> worlds = new java.util.HashSet<>();
        for (String world : settings.getStringList("back.disabled-worlds")) worlds.add(world.toLowerCase(java.util.Locale.ROOT));
        disabledWorlds = java.util.Set.copyOf(worlds);
    }

    /** Remembers {@code from} before a teleport to {@code to}, unless the move is tiny or the world is excluded. */
    public void teleported(Player player, Location from, Location to) {
        if (!ignored.isEmpty() && ignored.remove(player.getUniqueId())) return;
        if (!onTeleport) return;
        if (from == null || from.getWorld() == null || to == null || to.getWorld() == null) return;
        if (from.getWorld().equals(to.getWorld()) && from.distanceSquared(to) < MIN_DISTANCE * MIN_DISTANCE) return;
        remember(player, from);
    }

    public void died(Player player, Location at) {
        if (!onDeath) return;
        if (at != null && at.getWorld() != null) remember(player, at);
    }

    private void remember(Player player, Location location) {
        if (!disabledWorlds.isEmpty() && disabledWorlds.contains(location.getWorld().getName().toLowerCase(java.util.Locale.ROOT))) return;
        last.put(player.getUniqueId(), SavedLocation.of(location));
    }

    /** The remembered place, or null. */
    public SavedLocation last(UUID player) {
        return last.get(player);
    }

    public void forget(UUID player) {
        last.remove(player);
        saved.remove(player);
        ignored.remove(player);
    }

    /** back.keep-after-quit: reads the saved position; called off the server thread while the player logs in. */
    public void preload(UUID player) {
        if (!keep || last.containsKey(player)) return;
        SavedLocation location = store.load(player);
        if (location == null) return;
        saved.put(player, location);
        last.putIfAbsent(player, location);
    }

    /** The player leaves: their position is saved with back.keep-after-quit, and forgotten here. */
    public void quit(UUID player) {
        save(player);
        forget(player);
    }

    /** Saves the positions of everyone still online; called when the plugin stops, which happens before they leave. */
    public void saveAll() {
        for (UUID player : last.keySet()) save(player);
    }

    private void save(UUID player) {
        if (!keep) return;
        SavedLocation location = last.get(player);
        if (location != null && !location.equals(saved.put(player, location))) store.save(player, location);
    }

    /** The player's next teleport is DyHomes moving them after joining or respawning; it is not a place to return to. */
    public void ignoreNext(UUID player) {
        ignored.add(player);
    }

    /**
     * Ends {@link #ignoreNext(UUID)} once DyHomes' own teleport is done. Folia fires no teleport event for it, so the
     * mark would otherwise stay and swallow the player's next real teleport.
     */
    public void stopIgnoring(UUID player) {
        ignored.remove(player);
    }
}
