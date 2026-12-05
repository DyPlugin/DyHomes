package dev.dyhomes.listener;

import dev.dyhomes.DyHomes;
import dev.dyhomes.command.SpawnCommands;
import dev.dyhomes.storage.HomeStore;
import dev.dyhomes.teleport.BackService;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import dev.dyhomes.scheduler.Scheduler;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * Warmup cancellation, combat tags, /back positions, spawn on joining, respawning at the spawn or at home, and
 * unloading homes when a player leaves.
 */
public class PlayerListener implements Listener {
    private final DyHomes plugin;
    private final TeleportService teleports;
    private final HomeStore homes;
    private final SpawnCommands spawn;
    private final BackService back;
    // Read on every move and damage event; cached here and refreshed by reload() instead of read from config.yml.
    private volatile boolean cancelOnMove = true;
    private volatile boolean cancelOnDamage = true;
    private volatile boolean combatPlayersOnly = true;

    public PlayerListener(DyHomes plugin, TeleportService teleports, HomeStore homes, SpawnCommands spawn, BackService back) {
        this.plugin = plugin;
        this.teleports = teleports;
        this.homes = homes;
        this.spawn = spawn;
        this.back = back;
        reload();
    }

    public void reload() {
        cancelOnMove = plugin.getConfig().getBoolean("warmup.cancel-on-move", true);
        cancelOnDamage = plugin.getConfig().getBoolean("warmup.cancel-on-damage", true);
        combatPlayersOnly = plugin.getConfig().getBoolean("combat.players-only", true);
    }

    /**
     * Fires many times per second for every player, so it returns at once when no warmup is running anywhere,
     * and otherwise needs a single map lookup.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!cancelOnMove || !teleports.anyPending()) return;
        Location to = event.getTo();
        if (to == null) return;
        Player player = event.getPlayer();
        Location start = teleports.pendingStart(player);
        if (start == null) return;
        if (start.getBlockX() != to.getBlockX() || start.getBlockY() != to.getBlockY() || start.getBlockZ() != to.getBlockZ()
                || !start.getWorld().equals(to.getWorld())) {
            teleports.cancel(player, "move");
        }
    }

    /** Reads the player's homes while they log in, off the server thread, so their first /home needs no disk read. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED) homes.preload(event.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLogin(PlayerLoginEvent event) {
        // A login refused after the homes were read (full server, ban) does not keep them in memory.
        if (event.getResult() != PlayerLoginEvent.Result.ALLOWED) homes.unload(event.getPlayer().getUniqueId());
    }

    /** Another plugin or command moving the player during the warmup counts as moving. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        back.teleported(event.getPlayer(), event.getFrom(), event.getTo());
        if (cancelOnMove && teleports.hasPending(event.getPlayer())) {
            teleports.cancel(event.getPlayer(), "move");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        // Fires for every entity; players without a warmup are skipped before anything else is read.
        if (!(event.getEntity() instanceof Player player) || !cancelOnDamage || !teleports.anyPending()) return;
        if (teleports.hasPending(player)) teleports.cancel(player, "damage");
    }

    /**
     * combat.block-seconds: a player hit by another player (or, with combat.players-only off, by any mob) cannot
     * teleport for a while; the attacker neither. Returns at once for non-players and while the setting is 0.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombat(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !teleports.combatEnabled()) return;
        org.bukkit.entity.Entity damager = event.getDamager();
        if (damager instanceof org.bukkit.entity.Projectile projectile && projectile.getShooter() instanceof org.bukkit.entity.Entity shooter)
            damager = shooter;
        if (damager == victim || combatPlayersOnly && !(damager instanceof Player)) return;
        teleports.tagCombat(victim);
        if (damager instanceof Player attacker) teleports.tagCombat(attacker);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        teleports.cancelSilently(event.getPlayer());
        homes.unload(event.getPlayer().getUniqueId());
        back.forget(event.getPlayer().getUniqueId());
    }

    /**
     * New players go to the server spawn (spawn.on-first-join); with spawn.on-join every player goes to the spawn of
     * their world on each join, unless they have dyhomes.bypass.spawn-on-join. Only a spawn set with /setspawn counts.
     */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        boolean first = !player.hasPlayedBefore();
        if (first) {
            if (!plugin.getConfig().getBoolean("spawn.on-first-join", true) || plugin.spawnStore().spawn() == null) return;
        } else if (!plugin.getConfig().getBoolean("spawn.on-join", false) || !plugin.spawnStore().anySet()
                || player.hasPermission("dyhomes.bypass.spawn-on-join")) {
            return;
        }
        plugin.scheduler().runLater(player, () -> {
            if (!player.isOnline()) return;
            Location destination = first ? spawn.spawnLocation() : spawn.spawnLocation(player.getWorld());
            if (destination != null) moveNow(player, destination);
        }, 2L);
    }

    /** DyHomes moving a player by itself (joining, respawning on Folia); the place they left is not a /back target. */
    private void moveNow(Player player, Location destination) {
        java.util.UUID id = player.getUniqueId();
        back.ignoreNext(id);
        java.util.concurrent.CompletableFuture<Boolean> done = teleports.teleportNow(player, destination);
        if (done == null) back.stopIgnoring(id);
        else done.whenComplete((moved, failure) -> back.stopIgnoring(id));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        teleports.cancelSilently(event.getPlayer());
        if (event.isBedSpawn() || event.isAnchorSpawn()) return;
        Location home = respawnHome(event.getPlayer());
        if (home != null) {
            event.setRespawnLocation(home);
            return;
        }
        if (!plugin.getConfig().getBoolean("spawn.on-respawn", true) || !plugin.spawnStore().anySet()) return;
        // With spawn.per-world the spawn of the world the player died in; otherwise the server spawn.
        Location destination = spawn.respawnLocation(event.getPlayer().getWorld());
        if (destination != null) event.setRespawnLocation(destination);
    }

    /**
     * spawn.respawn-at-home: the home a player without a bed or respawn anchor comes back to life at; their home
     * named "home", or their only home. Null when the setting is off, there is no such home, its world is not loaded or
     * the player's DyClaim access there is gone.
     */
    Location respawnHome(Player player) {
        if (!plugin.getConfig().getBoolean("spawn.respawn-at-home", false)) return null;
        java.util.UUID id = player.getUniqueId();
        dev.dyhomes.model.Home home = homes.home(id, dev.dyhomes.model.Names.DEFAULT_HOME).orElse(null);
        if (home == null) {
            java.util.List<dev.dyhomes.model.Home> owned = homes.homes(id);
            if (owned.size() == 1) home = owned.get(0);
        }
        Location location = home == null ? null : home.location().toLocation();
        if (location == null) return null;
        dev.dyhomes.claim.ClaimAccess claims = plugin.claims();
        if (claims != null && claims.canUse(player, location) != dev.dyhomes.claim.ClaimAccess.Result.ALLOWED) return null;
        return location;
    }

    /**
     * Folia does not fire PlayerRespawnEvent. There the player is moved to the spawn once they are alive again,
     * unless they have a bed or respawn anchor.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        teleports.cancelSilently(player);
        back.died(player, player.getLocation());
        if (!Scheduler.FOLIA) return;
        boolean toSpawn = plugin.getConfig().getBoolean("spawn.on-respawn", true) && plugin.spawnStore().anySet();
        if (!toSpawn && !plugin.getConfig().getBoolean("spawn.respawn-at-home", false)) return;
        if (player.getBedSpawnLocation() != null) return;
        awaitRespawn(player, player.getWorld(), 0);
    }

    private void awaitRespawn(Player player, org.bukkit.World died, int attempts) {
        plugin.scheduler().runLater(player, () -> {
            if (!player.isOnline()) return;
            if (player.isDead()) {
                if (attempts < 1200) awaitRespawn(player, died, attempts + 1); // Waits up to ten minutes on the death screen.
                return;
            }
            Location destination = respawnHome(player);
            if (destination == null && plugin.getConfig().getBoolean("spawn.on-respawn", true) && plugin.spawnStore().anySet())
                destination = spawn.respawnLocation(died);
            if (destination != null) moveNow(player, destination);
        }, 10L);
    }
}
