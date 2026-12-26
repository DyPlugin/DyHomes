package dev.dyhomes;

import dev.dyhomes.claim.ClaimAccess;
import dev.dyhomes.command.BackCommand;
import dev.dyhomes.command.DyHomesCommand;
import dev.dyhomes.command.HomeCommands;
import dev.dyhomes.command.SpawnCommands;
import dev.dyhomes.command.WarpCommands;
import dev.dyhomes.economy.EconomyService;
import dev.dyhomes.lang.Language;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.listener.PlayerListener;
import dev.dyhomes.map.MapService;
import dev.dyhomes.rank.RankRules;
import dev.dyhomes.scheduler.Scheduler;
import dev.dyhomes.storage.HomeStore;
import dev.dyhomes.storage.PlayerDataStore;
import dev.dyhomes.storage.PublicHomeIndex;
import dev.dyhomes.storage.SpawnStore;
import dev.dyhomes.storage.WarpStore;
import dev.dyhomes.teleport.BackService;
import dev.dyhomes.teleport.TeleportService;
import dev.dyhomes.update.ModrinthUpdateChecker;
import org.bukkit.Location;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public class DyHomes extends JavaPlugin {
    /** bStats plugin id for DyHomes (https://bstats.org/plugin/bukkit/DyHomes/34939). */
    static final int BSTATS_ID = 34939;

    private static DyHomes instance;
    /** Releases whose stock message texts are bundled, so texts nobody edited follow the current wording. */
    static final java.util.List<String> LEGACY_VERSIONS = java.util.List.of("1.0.0-BETA", "1.0.0", "1.1.0", "1.2.0", "1.3.0");

    private Scheduler scheduler;
    private PlayerDataStore playerData;
    private HomeStore homes;
    private WarpStore warps;
    private SpawnStore spawns;
    private PublicHomeIndex publicHomes;
    private dev.dyhomes.storage.SharedHomeIndex sharedHomes;
    private PlayerListener playerListener;
    private dev.dyhomes.listener.WarpSignListener warpSigns;
    private dev.dyhomes.storage.IoQueue io;
    private dev.dyhomes.storage.BackStore savedBack;
    private BackService back;
    private MapService maps;
    private MessageService messages;
    private RankRules ranks;
    private EconomyService economy;
    private ClaimAccess claims;
    private TeleportService teleports;
    private dev.dyhomes.teleport.TpaService tpa;
    private SpawnCommands spawnCommands;
    private ModrinthUpdateChecker updateChecker;
    private Object placeholders;
    private dev.dyhomes.lib.bstats.bukkit.Metrics metrics;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();
        if (!validateFiles()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getConfig().options().copyDefaults(true);
        saveConfig();
        for (Language language : Language.values()) ensureMessageDefaults(language.fileName());

        scheduler = new Scheduler(this);
        // Every data file is written off the server thread, two at a time; offline players' homes are read there too.
        io = new dev.dyhomes.storage.IoQueue(task -> scheduler.runAsync(task), 2, getLogger());
        playerData = new PlayerDataStore(getDataFolder(), getLogger(), io);
        homes = new HomeStore(getDataFolder(), getLogger(), io);
        warps = new WarpStore(getDataFolder(), getLogger(), io);
        spawns = new SpawnStore(getDataFolder(), getLogger(), io);
        publicHomes = new PublicHomeIndex(getDataFolder(), getLogger(), io);
        sharedHomes = new dev.dyhomes.storage.SharedHomeIndex(getDataFolder(), getLogger(), io);
        savedBack = new dev.dyhomes.storage.BackStore(getDataFolder(), getLogger(), io);
        back = new BackService(this::getConfig, savedBack);
        messages = new MessageService(this, playerData);
        ranks = new RankRules(this::getConfig);
        economy = new EconomyService(this);
        getServer().getPluginManager().registerEvents(economy, this);
        claims = new ClaimAccess(this);
        teleports = new TeleportService(this, messages, economy, claims, scheduler, ranks);
        spawnCommands = new SpawnCommands(this, messages, spawns, teleports);

        HomeCommands homeCommands = new HomeCommands(this, messages, homes, teleports, claims, economy, ranks, publicHomes, sharedHomes);
        WarpCommands warpCommands = new WarpCommands(this, messages, warps, teleports);
        register(homeCommands, "home", "homes", "sethome", "delhome", "publichome", "phome", "phomes", "renamehome", "homedesc",
                "homeinvite", "homeuninvite");
        register(new BackCommand(this, messages, back, teleports), "back");
        register(warpCommands, "warp", "warps", "setwarp", "delwarp");
        register(spawnCommands, "spawn", "setspawn");
        tpa = new dev.dyhomes.teleport.TpaService();
        dev.dyhomes.command.TpaCommands tpaCommands = new dev.dyhomes.command.TpaCommands(this, messages, teleports, tpa, playerData);
        register(tpaCommands, "tpa", "tpahere", "tpaall", "tpaccept", "tpdeny", "tpacancel", "tpatoggle", "tpauto");
        getServer().getPluginManager().registerEvents(tpaCommands, this);
        register(new DyHomesCommand(this, messages, playerData, homes, warps, spawns, publicHomes), "dyhomes");

        playerListener = new PlayerListener(this, teleports, homes, spawnCommands, back);
        getServer().getPluginManager().registerEvents(playerListener, this);
        warpSigns = new dev.dyhomes.listener.WarpSignListener(this, messages, warps, warpCommands);
        getServer().getPluginManager().registerEvents(warpSigns, this);
        // After /reload or a plugin manager, players are online already and neither log in nor join again.
        for (org.bukkit.entity.Player online : getServer().getOnlinePlayers()) {
            playerListener.preload(online.getUniqueId());
            tpaCommands.loadChoice(online);
        }
        // Once a minute: files that could not be written are tried again, and data of unfinished logins is dropped.
        scheduler.runGlobalTimer(() -> {
            retryFailedWrites();
            playerListener.dropUnfinishedLogins(System.currentTimeMillis());
        }, 1200L, 1200L);
        startPlaceholders();
        startMetrics();
        maps = new MapService(this);
        // Map plugins may enable after DyHomes; start the markers once the server has finished loading.
        scheduler.runGlobal(maps::start);
        if (!publicHomes.loaded() || !sharedHomes.loaded()) rebuildIndexes(!publicHomes.loaded(), !sharedHomes.loaded());
        updateChecker = new ModrinthUpdateChecker(this, messages);
        updateChecker.start();
        getLogger().info("DyHomes " + getDescription().getVersion() + " enabled" + (Scheduler.FOLIA ? " (Folia)." : "."));
    }

    @Override
    public void onDisable() {
        if (teleports != null) teleports.cancelAll();
        if (maps != null) maps.stop();
        if (updateChecker != null) updateChecker.cancel();
        // Changes still waiting to be written are written now, on this thread.
        if (io != null) io.close();
        if (back != null) back.saveAll();
        boolean saved = homes == null || homes.flush();
        if (warps != null) saved &= warps.flush();
        if (spawns != null) saved &= spawns.flush();
        if (playerData != null) saved &= playerData.flush();
        if (publicHomes != null) saved &= publicHomes.flush();
        if (sharedHomes != null) saved &= sharedHomes.flush();
        if (savedBack != null) saved &= savedBack.flush();
        if (!saved) getLogger().severe("Some data files could not be written; the latest changes in them are lost. Check the disk space and the file permissions.");
        stopPlaceholders();
        if (metrics != null) metrics.shutdown();
        if (scheduler != null) scheduler.cancelAll();
        getLogger().info("DyHomes disabled.");
    }

    private void retryFailedWrites() {
        homes.retry();
        warps.retry();
        spawns.retry();
        playerData.retry();
        publicHomes.retry();
        sharedHomes.retry();
        savedBack.retry();
    }

    private <T extends CommandExecutor & TabCompleter> void register(T handler, String... names) {
        for (String name : names) {
            PluginCommand command = getCommand(name);
            if (command == null) continue;
            command.setExecutor(handler);
            command.setTabCompleter(handler);
        }
    }

    public boolean tryReloadPlugin() {
        if (!validateFiles()) return false;
        teleports.cancelAll();
        reloadConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        for (Language language : Language.values()) ensureMessageDefaults(language.fileName());
        playerData.reload();
        homes.flush();
        homes.clearCache();
        warps.reload();
        spawns.reload();
        publicHomes.reload();
        sharedHomes.reload();
        messages.reload();
        teleports.reload();
        back.reload();
        playerListener.reload();
        warpSigns.reload();
        // Online players' homes are read again off the server thread, so their next /home needs no disk read.
        for (org.bukkit.entity.Player online : getServer().getOnlinePlayers()) playerListener.preload(online.getUniqueId());
        economy.reload();
        updateChecker.reload();
        stopPlaceholders();
        startPlaceholders();
        maps.start();
        return true;
    }

    /** Applies setting changes only if the whole staged configuration is valid, then reloads. */
    public boolean applyConfigChanges(Map<String, Object> changes) {
        try {
            YamlConfiguration staged = new YamlConfiguration();
            staged.loadFromString(getConfig().saveToString());
            changes.forEach(staged::set);
            ConfigValidator.validate(staged);
            dev.dyhomes.storage.YamlFiles.save(staged, new File(getDataFolder(), "config.yml"));
            return tryReloadPlugin();
        } catch (Exception exception) {
            getLogger().warning("Setting change rejected; running settings retained: " + exception.getMessage());
            return false;
        }
    }

    private boolean validateFiles() {
        try {
            YamlConfiguration staged = new YamlConfiguration();
            staged.load(new File(getDataFolder(), "config.yml"));
            ConfigValidator.validate(staged);
            for (Language language : Language.values()) {
                File file = new File(getDataFolder(), language.fileName());
                if (file.exists()) new YamlConfiguration().load(file);
            }
            return true;
        } catch (Exception exception) {
            getLogger().warning("Configuration rejected; running settings retained: " + exception.getMessage());
            return false;
        }
    }

    public static DyHomes getInstance() { return instance; }
    public Scheduler scheduler() { return scheduler; }
    public HomeStore homeStore() { return homes; }
    public WarpStore warpStore() { return warps; }
    public SpawnStore spawnStore() { return spawns; }
    public MessageService messages() { return messages; }
    public RankRules ranks() { return ranks; }
    public TeleportService teleports() { return teleports; }
    public PublicHomeIndex publicHomes() { return publicHomes; }
    public dev.dyhomes.storage.SharedHomeIndex sharedHomes() { return sharedHomes; }
    public BackService back() { return back; }
    public ClaimAccess claims() { return claims; }
    public EconomyService economy() { return economy; }
    public dev.dyhomes.teleport.TpaService tpa() { return tpa; }
    public MapService maps() { return maps; }
    public Location spawnLocation() { return spawnCommands == null ? null : spawnCommands.spawnLocation(); }

    /** PlaceholderAPI classes are only touched when that plugin is present and the switch is on. */
    private void startPlaceholders() {
        if (placeholders != null || !getConfig().getBoolean("integrations.placeholderapi.enabled", true)) return;
        org.bukkit.plugin.Plugin papi = getServer().getPluginManager().getPlugin("PlaceholderAPI");
        if (papi == null || !papi.isEnabled()) return;
        try {
            placeholders = dev.dyhomes.hook.PlaceholderHook.register(this);
            if (placeholders != null) getLogger().info("PlaceholderAPI placeholders registered (%dyhomes_...%).");
        } catch (LinkageError | RuntimeException exception) {
            getLogger().warning("PlaceholderAPI hook failed: " + exception);
        }
    }

    private void stopPlaceholders() {
        if (placeholders == null) return;
        try {
            dev.dyhomes.hook.PlaceholderHook.unregister(placeholders);
        } catch (LinkageError | RuntimeException ignored) {
            // PlaceholderAPI is already gone.
        }
        placeholders = null;
    }

    /**
     * Builds public-homes.yml and shared-homes.yml from the homes files, for servers upgrading from a version
     * without them. Each homes file is read once for both.
     */
    private void rebuildIndexes(boolean publicIndex, boolean sharedIndex) {
        scheduler.runAsync(() -> {
            java.util.List<PublicHomeIndex.Entry> entries = new java.util.ArrayList<>();
            java.util.List<dev.dyhomes.storage.SharedHomeIndex.Entry> shared = new java.util.ArrayList<>();
            for (java.util.UUID owner : homes.owners()) {
                String ownerName = null;
                for (dev.dyhomes.model.Home home : homes.peek(owner)) {
                    if (!home.publicHome() && home.invited().isEmpty()) continue;
                    if (ownerName == null) ownerName = name(owner);
                    if (home.publicHome()) entries.add(new PublicHomeIndex.Entry(owner, ownerName, home.name()));
                    for (java.util.UUID guest : home.invited())
                        shared.add(new dev.dyhomes.storage.SharedHomeIndex.Entry(owner, ownerName, home.name(), guest, name(guest)));
                }
            }
            if (publicIndex) publicHomes.replace(entries);
            if (sharedIndex) sharedHomes.replace(shared);
        });
    }

    private String name(java.util.UUID player) {
        String name = getServer().getOfflinePlayer(player).getName();
        return name == null ? player.toString().substring(0, 8) : name;
    }

    private void startMetrics() {
        if (BSTATS_ID <= 0 || !getConfig().getBoolean("metrics.enabled", true)) return;
        try {
            metrics = new dev.dyhomes.lib.bstats.bukkit.Metrics(this, BSTATS_ID);
            metrics.addCustomChart(new dev.dyhomes.lib.bstats.charts.SimplePie("language_mode", () -> getConfig().getString("language.default", "auto")));
            metrics.addCustomChart(new dev.dyhomes.lib.bstats.charts.SimplePie("economy", () -> economy.enabled() && economy.available() ? "On" : "Off"));
            metrics.addCustomChart(new dev.dyhomes.lib.bstats.charts.SimplePie("default_home_limit", () -> String.valueOf(getConfig().getInt("homes.default-limit", 3))));
            metrics.addCustomChart(new dev.dyhomes.lib.bstats.charts.SimplePie("placeholderapi", () -> placeholders != null ? "Yes" : "No"));
            metrics.addCustomChart(new dev.dyhomes.lib.bstats.charts.SimplePie("dyclaim", () -> getServer().getPluginManager().isPluginEnabled("DyClaim") ? "Yes" : "No"));
            metrics.addCustomChart(new dev.dyhomes.lib.bstats.charts.SimplePie("folia", () -> Scheduler.FOLIA ? "Yes" : "No"));
        } catch (RuntimeException exception) {
            getLogger().warning("bStats could not start: " + exception.getMessage());
        }
    }

    private void ensureMessageDefaults(String fileName) {
        File file = new File(getDataFolder(), fileName);
        if (!file.exists()) {
            saveResource(fileName, false);
            return;
        }
        try (InputStream input = getResource(fileName)) {
            if (input == null) return;
            YamlConfiguration existing = new YamlConfiguration();
            existing.load(file);
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(input, StandardCharsets.UTF_8));
            boolean changed = false;
            for (String version : LEGACY_VERSIONS) changed |= copyMissing(defaults, existing, legacy(fileName, version));
            if (changed) dev.dyhomes.storage.YamlFiles.save(existing, file);
        } catch (Exception exception) {
            getLogger().warning("Could not add missing message keys to " + fileName + ": " + exception.getMessage());
        }
    }

    /** The bundled text of a message file from an older release, used to recognise texts nobody edited. */
    private YamlConfiguration legacy(String fileName, String version) {
        try (InputStream input = getResource("legacy/" + fileName.replace(".yml", "-" + version + ".yml"))) {
            if (input == null) return new YamlConfiguration();
            return YamlConfiguration.loadConfiguration(new InputStreamReader(input, StandardCharsets.UTF_8));
        } catch (Exception exception) {
            return new YamlConfiguration();
        }
    }

    /**
     * Adds keys that are new in this version. A text is only replaced when it is still exactly the stock text of
     * an older release (for example a help list that now has more commands); edited texts are never changed.
     */
    static boolean copyMissing(ConfigurationSection defaults, ConfigurationSection target, ConfigurationSection stock) {
        boolean changed = false;
        for (String key : defaults.getKeys(false)) {
            ConfigurationSection section = defaults.getConfigurationSection(key);
            if (section != null) {
                ConfigurationSection existing = target.getConfigurationSection(key);
                if (existing == null) {
                    if (target.contains(key)) continue;
                    existing = target.createSection(key);
                    changed = true;
                }
                ConfigurationSection oldStock = stock == null ? null : stock.getConfigurationSection(key);
                changed |= copyMissing(section, existing, oldStock);
            } else if (!target.contains(key)) {
                target.set(key, defaults.get(key));
                changed = true;
            } else if (stock != null && stock.contains(key) && !(stock.get(key) instanceof ConfigurationSection)
                    && java.util.Objects.equals(target.get(key), stock.get(key))
                    && !java.util.Objects.equals(target.get(key), defaults.get(key))) {
                target.set(key, defaults.get(key));
                changed = true;
            }
        }
        return changed;
    }
}
