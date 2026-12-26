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
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * Warmup cancellation, combat tags, protection after a teleport, /back positions, spawn on joining, respawning at the
 * spawn or at home, and unloading homes when a player leaves.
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
    /** Players whose data was read while logging in and who have not joined yet, with the time it was read. */
    private final java.util.Map<java.util.UUID, Long> loggingIn = new java.util.concurrent.ConcurrentHashMap<>();
    /** A login that has not finished after this long was refused or given up; its data is dropped. */
    private static final long LOGIN_MILLIS = 5 * 60_000L;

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

    /**
     * Reads the player's homes and saved /back position while they log in, off the server thread, so their first /home
     * needs no disk read. PlayerLoginEvent is not used: on Paper 1.21.7 and later, one plugin listening to it turns off
     * the server's re-configuration API for everyone.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        long now = System.currentTimeMillis();
        dropUnfinishedLogins(now);
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        loggingIn.put(event.getUniqueId(), now);
        homes.preload(event.getUniqueId());
        back.preload(event.getUniqueId());
    }

    /** Reads an online player's homes and saved /back position off the server thread. */
    public void preload(java.util.UUID id) {
        plugin.scheduler().runAsync(() -> {
            homes.preload(id);
            back.preload(id);
            if (plugin.getServer().getPlayer(id) != null) return;
            homes.unload(id); // Left in the meantime.
            back.forget(id);
        });
    }

    /** Forgets what was read for logins that were refused afterwards (full server, ban) or never finished. */
    public void dropUnfinishedLogins(long now) {
        loggingIn.forEach((id, since) -> {
            if (now - since < LOGIN_MILLIS || !loggingIn.remove(id, since) || plugin.getServer().getPlayer(id) != null) return;
            homes.unload(id);
            back.forget(id);
        });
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
        org.bukkit.entity.Entity damager = source(event);
        if (damager == null || damager == victim || combatPlayersOnly && !(damager instanceof Player)) return;
        teleports.tagCombat(victim);
        if (damager instanceof Player attacker) teleports.tagCombat(attacker);
    }

    /** Who caused the damage: the shooter of an arrow or other projectile, otherwise the damaging entity itself. */
    private static org.bukkit.entity.Entity source(EntityDamageByEntityEvent event) {
        org.bukkit.entity.Entity damager = event.getDamager();
        return damager instanceof org.bukkit.entity.Projectile projectile
                && projectile.getShooter() instanceof org.bukkit.entity.Entity shooter ? shooter : damager;
    }

    /**
     * teleport.invulnerable-seconds: a player who just arrived takes no damage, except from the void and /kill. Their
     * own attack ends the protection. Returns at once while nobody is protected.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onProtected(EntityDamageEvent event) {
        if (!teleports.anyProtected()) return;
        if (event instanceof EntityDamageByEntityEvent attack && source(attack) instanceof Player attacker && attacker != event.getEntity())
            teleports.endProtection(attacker);
        if (event.getEntity() instanceof Player player && teleports.isProtected(player)) {
            // By name: the causes differ between server versions.
            String cause = event.getCause().name();
            if (!cause.equals("VOID") && !cause.equals("KILL") && !cause.equals("SUICIDE")) event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        teleports.forget(event.getPlayer());
        homes.unload(event.getPlayer().getUniqueId());
        back.quit(event.getPlayer().getUniqueId());
    }

    /**
     * New players go to the server spawn (spawn.on-first-join); with spawn.on-join every player goes to the spawn of
     * their world on each join, unless they have dyhomes.bypass.spawn-on-join. Only a spawn set with /setspawn counts.
     */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Not in memory when the login took longer than LOGIN_MILLIS, or when the player's old connection ended after the
        // new login had read the homes; they are read again.
        if (loggingIn.remove(player.getUniqueId()) == null || !homes.cached(player.getUniqueId())) preload(player.getUniqueId());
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
        if (Scheduler.FOLIA || event.isBedSpawn() || event.isAnchorSpawn()) return; // Folia: see onDeath.
        Location home = respawnHome(event.getPlayer());
        // An unsafe home (lava, no floor) would kill the player again and again; they respawn as without a home.
        if (home != null && teleports.safe(home)) {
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
     * unless they have a bed or respawn anchor. A death that another plugin cancelled on Paper is no death.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        teleports.cancelSilently(player);
        back.died(player, player.getLocation());
        if (!Scheduler.FOLIA) return;
        boolean toSpawn = plugin.getConfig().getBoolean("spawn.on-respawn", true) && plugin.spawnStore().anySet();
        if (!toSpawn && !plugin.getConfig().getBoolean("spawn.respawn-at-home", false)) return;
        RespawnPoint point = respawnPoint(player);
        if (point != RespawnPoint.SET) awaitRespawn(player, player.getWorld(), point, 0);
    }

    enum RespawnPoint { SET, NONE, UNKNOWN }

    /**
     * Whether the player has a bed or respawn anchor. The server reads its block for the answer; on Folia that fails
     * while the bed is in a chunk another region would have to load, which gives UNKNOWN.
     */
    static RespawnPoint respawnPoint(Player player) {
        try {
            return player.getBedSpawnLocation() != null ? RespawnPoint.SET : RespawnPoint.NONE;
        } catch (RuntimeException otherRegion) {
            return RespawnPoint.UNKNOWN;
        }
    }

    private void awaitRespawn(Player player, org.bukkit.World died, RespawnPoint point, int attempts) {
        plugin.scheduler().runLater(player, () -> {
            if (!player.isOnline()) return;
            if (player.isDead()) {
                if (attempts < 1200) awaitRespawn(player, died, point, attempts + 1); // Waits up to ten minutes on the death screen.
                return;
            }
            // Now the player stands at their bed if it was there. In the Nether they used a respawn anchor, whose
            // last charge may be gone; a player without either always comes back in another world.
            if (point == RespawnPoint.UNKNOWN && (respawnPoint(player) != RespawnPoint.NONE
                    || player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER)) return;
            moveAfterRespawn(player, died);
        }, 10L);
    }

    /** Folia: moves a player who is alive again to their home when it is safe, otherwise to the spawn. */
    void moveAfterRespawn(Player player, org.bukkit.World died) {
        Location home = respawnHome(player);
        if (home == null) {
            moveToSpawn(player, died);
            return;
        }
        teleports.checkSafe(home).whenComplete((safe, failure) -> plugin.scheduler().run(player, () -> {
            if (!player.isOnline()) return;
            if (failure == null && Boolean.TRUE.equals(safe)) moveNow(player, home);
            else moveToSpawn(player, died);
        }));
    }

    private void moveToSpawn(Player player, org.bukkit.World died) {
        if (!plugin.getConfig().getBoolean("spawn.on-respawn", true) || !plugin.spawnStore().anySet()) return;
        Location destination = spawn.respawnLocation(died);
        if (destination != null) moveNow(player, destination);
    }
}
