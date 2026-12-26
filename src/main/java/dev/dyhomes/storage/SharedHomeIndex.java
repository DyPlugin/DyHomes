package dev.dyhomes.storage;

import dev.dyhomes.model.Home;
import dev.dyhomes.model.Names;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Which homes were shared with which players (/homeinvite), in shared-homes.yml, so a guest's shared homes can be
 * listed and completed without reading every player's file. Like {@link PublicHomeIndex}, the owner's homes file
 * stays the source of truth: a shared home is only used after the owner's file confirms the invitation.
 */
public class SharedHomeIndex {
    /** One invitation: the home's owner and name, and the invited player. Names are as last seen. */
    public record Entry(UUID owner, String ownerName, String home, UUID guest, String guestName) {
        String homeKey() {
            return owner + ":" + Names.key(home);
        }

        /** "owner:home", as typed after /home. */
        public String shown() {
            return ownerName + ":" + home;
        }
    }

    private final File file;
    private final Logger logger;
    private final DeferredWriter writer;
    /** Invitations per guest. */
    private final Map<UUID, List<Entry>> byGuest = new HashMap<>();
    /** Invited players' names per home ("owner:home"), so /homes hover text needs no search through every invitation. */
    private final Map<String, List<Entry>> byHome = new HashMap<>();
    private boolean loaded;

    public SharedHomeIndex(File dataFolder, Logger logger) {
        this(dataFolder, logger, null);
    }

    /** With an executor, shared-homes.yml is written off the calling thread; null writes at once. */
    public SharedHomeIndex(File dataFolder, Logger logger, Executor io) {
        this.file = new File(dataFolder, "shared-homes.yml");
        this.logger = logger;
        this.writer = new DeferredWriter(file, logger, io);
        reload();
    }

    public synchronized void reload() {
        if (!writer.flush()) return; // The change in memory is newer than the file.
        byGuest.clear();
        byHome.clear();
        loaded = file.exists();
        try {
            ConfigurationSection section = YamlFiles.load(file).getConfigurationSection("shared");
            if (section != null) for (String key : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(key);
                if (entry == null) continue;
                try {
                    Entry value = new Entry(UUID.fromString(entry.getString("owner", "")), entry.getString("owner-name", "?"),
                            entry.getString("home", ""), UUID.fromString(entry.getString("guest", "")), entry.getString("guest-name", "?"));
                    if (Names.valid(value.home())) add(value);
                } catch (IllegalArgumentException invalid) {
                    logger.warning("Skipping invalid shared home '" + key + "' in shared-homes.yml");
                }
            }
        } catch (Exception exception) {
            logger.warning("Could not read shared-homes.yml; it will be rebuilt: " + exception.getMessage());
            loaded = false;
        }
    }

    /** False before the first save, for example right after upgrading from 1.1.0. */
    public synchronized boolean loaded() {
        return loaded;
    }

    /** Homes shared with the guest, sorted by owner and home name. */
    public synchronized List<Entry> sharedWith(UUID guest) {
        List<Entry> list = byGuest.get(guest);
        return list == null ? List.of() : List.copyOf(list);
    }

    /** Names of the players a home is shared with, sorted. */
    public synchronized List<String> guestNames(UUID owner, String home) {
        List<Entry> invited = byHome.get(owner + ":" + Names.key(home));
        if (invited == null) return List.of();
        List<String> names = new ArrayList<>(invited.size());
        for (Entry entry : invited) names.add(entry.guestName());
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /**
     * Records who a home is shared with now; a deleted home ({@code exists} false) is removed. {@code names} gives
     * the name of an invited player, or null when unknown.
     */
    public synchronized void update(Home home, String ownerName, boolean exists, Function<UUID, String> names) {
        boolean changed = removeHome(home.owner() + ":" + home.key());
        if (exists) for (UUID guest : home.invited()) {
            String guestName = names.apply(guest);
            add(new Entry(home.owner(), ownerName, home.name(), guest, guestName == null ? guest.toString().substring(0, 8) : guestName));
            changed = true;
        }
        if (changed) save();
    }

    /** Forgets a renamed home under its old name; the caller then records it under the new one. */
    public synchronized void forget(UUID owner, String home) {
        if (removeHome(owner + ":" + Names.key(home))) save();
    }

    /** Replaces the whole index, used when it is rebuilt from the homes files. */
    public synchronized void replace(List<Entry> rebuilt) {
        byGuest.clear();
        byHome.clear();
        for (Entry entry : rebuilt) add(entry);
        save();
    }

    /** Removes every invitation to one home; only the invited players' lists are touched. */
    private boolean removeHome(String homeKey) {
        List<Entry> invited = byHome.remove(homeKey);
        if (invited == null) return false;
        for (Entry entry : invited) {
            List<Entry> list = byGuest.get(entry.guest());
            if (list == null) continue;
            list.removeIf(existing -> existing.homeKey().equals(homeKey));
            if (list.isEmpty()) byGuest.remove(entry.guest());
        }
        return true;
    }

    private void add(Entry entry) {
        List<Entry> home = byHome.computeIfAbsent(entry.homeKey(), key -> new ArrayList<>());
        home.removeIf(existing -> existing.guest().equals(entry.guest()));
        home.add(entry);
        List<Entry> list = byGuest.computeIfAbsent(entry.guest(), key -> new ArrayList<>());
        list.removeIf(existing -> existing.homeKey().equals(entry.homeKey()));
        list.add(entry);
        list.sort(Comparator.comparing((Entry value) -> value.ownerName().toLowerCase(Locale.ROOT))
                .thenComparing(value -> Names.key(value.home())));
    }

    private void save() {
        // A copy of the entries is enough here; the file's text is built in the background.
        List<Entry> snapshot = new ArrayList<>();
        for (List<Entry> list : byGuest.values()) snapshot.addAll(list);
        writer.submit(() -> serialise(snapshot));
        loaded = true;
    }

    private static String serialise(List<Entry> entries) {
        YamlConfiguration data = new YamlConfiguration();
        data.createSection("shared");
        Map<String, Entry> ordered = new LinkedHashMap<>();
        for (Entry entry : entries) ordered.put(entry.homeKey() + ":" + entry.guest(), entry);
        int i = 0;
        for (Entry entry : ordered.values()) {
            ConfigurationSection section = data.createSection("shared." + i++);
            section.set("owner", entry.owner().toString());
            section.set("owner-name", entry.ownerName());
            section.set("home", entry.home());
            section.set("guest", entry.guest().toString());
            section.set("guest-name", entry.guestName());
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
