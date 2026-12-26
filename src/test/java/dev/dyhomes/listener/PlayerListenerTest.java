package dev.dyhomes.listener;

import dev.dyhomes.DyHomes;
import dev.dyhomes.command.SpawnCommands;
import dev.dyhomes.scheduler.Scheduler;
import dev.dyhomes.storage.HomeStore;
import dev.dyhomes.teleport.BackService;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The move and damage listeners return early and read cached settings; homes are read while players log in. */
class PlayerListenerTest {
    private final YamlConfiguration config = new YamlConfiguration();
    private final DyHomes plugin = mock(DyHomes.class);
    private final TeleportService teleports = mock(TeleportService.class);
    private final HomeStore homes = mock(HomeStore.class);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final PlayerListener listener;
    private final org.bukkit.Server server = mock(org.bukkit.Server.class);
    private final UUID id = UUID.randomUUID();

    PlayerListenerTest() {
        when(plugin.getConfig()).thenReturn(config);
        listener = new PlayerListener(plugin, teleports, homes, mock(SpawnCommands.class), new BackService(() -> config));
    }

    private PlayerMoveEvent move(double x) {
        return new PlayerMoveEvent(player, new Location(world, 0, 64, 0), new Location(world, x, 64, 0));
    }

    @Test void movesWithoutAnyWarmupNeedNoLookup() {
        listener.onMove(move(5));
        verify(teleports, never()).pendingStart(any());
        verify(teleports, never()).cancel(any(), anyString());
    }

    @Test void leavingTheStartBlockCancelsTheWarmup() {
        when(teleports.anyPending()).thenReturn(true);
        when(teleports.pendingStart(player)).thenReturn(new Location(world, 0.5, 64, 0.5));
        listener.onMove(move(0.9));
        verify(teleports, never()).cancel(any(), anyString());
        listener.onMove(move(3));
        verify(teleports).cancel(player, "move");
    }

    @Test void cachedSwitchesFollowAReload() {
        when(teleports.anyPending()).thenReturn(true);
        when(teleports.pendingStart(player)).thenReturn(new Location(world, 0.5, 64, 0.5));
        config.set("warmup.cancel-on-move", false);
        listener.onMove(move(3));
        verify(teleports).cancel(player, "move"); // The setting is read again only on reload.
        verify(teleports, times(1)).pendingStart(player);
        listener.reload();
        listener.onMove(move(3));
        verify(teleports, times(1)).pendingStart(player);
    }

    @Test void damageToOtherEntitiesIsIgnoredAtOnce() {
        Zombie zombie = mock(Zombie.class);
        EntityDamageEvent event = mock(EntityDamageEvent.class);
        when(event.getEntity()).thenReturn(zombie);
        when(teleports.anyPending()).thenReturn(true);
        listener.onDamage(event);
        verify(teleports, never()).hasPending(any());
    }

    @Test void homesAreReadWhileThePlayerLogsIn() throws Exception {
        UUID id = UUID.randomUUID();
        AsyncPlayerPreLoginEvent event = mock(AsyncPlayerPreLoginEvent.class);
        when(event.getUniqueId()).thenReturn(id);
        when(event.getLoginResult()).thenReturn(AsyncPlayerPreLoginEvent.Result.ALLOWED);
        listener.onPreLogin(event);
        verify(homes).preload(id);
    }

    private HomeStore store() throws Exception {
        java.io.File folder = java.nio.file.Files.createTempDirectory("dyhomes").toFile();
        HomeStore store = new HomeStore(folder, java.util.logging.Logger.getLogger("test"));
        store.put(new dev.dyhomes.model.Home(id, "base", new dev.dyhomes.model.SavedLocation("world", null, 1, 64, 1, 0f, 0f), 1L));
        store.unload(id);
        Scheduler scheduler = mock(Scheduler.class);
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runAsync(any());
        when(plugin.scheduler()).thenReturn(scheduler);
        when(plugin.getServer()).thenReturn(server);
        when(player.getUniqueId()).thenReturn(id);
        return store;
    }

    private AsyncPlayerPreLoginEvent login(AsyncPlayerPreLoginEvent.Result result) {
        AsyncPlayerPreLoginEvent event = mock(AsyncPlayerPreLoginEvent.class);
        when(event.getUniqueId()).thenReturn(id);
        when(event.getLoginResult()).thenReturn(result);
        return event;
    }

    private AsyncPlayerPreLoginEvent login() {
        return login(AsyncPlayerPreLoginEvent.Result.ALLOWED);
    }

    @Test void aRefusedLoginLeavesNoHomesInMemory() throws Exception {
        HomeStore store = store();
        PlayerListener listener = new PlayerListener(plugin, teleports, store, mock(SpawnCommands.class), new BackService(() -> config));
        listener.onPreLogin(login(AsyncPlayerPreLoginEvent.Result.KICK_BANNED));
        assertFalse(store.cached(id), "refused before the homes were read");
        listener.onPreLogin(login());
        assertTrue(store.cached(id));
        // The server was full: the player never joins, and no event says so.
        listener.dropUnfinishedLogins(System.currentTimeMillis() + 60_000L);
        assertTrue(store.cached(id), "the login may still be running");
        listener.dropUnfinishedLogins(System.currentTimeMillis() + 6 * 60_000L);
        assertFalse(store.cached(id));
    }

    @Test void aSlowJoinKeepsItsHomes() throws Exception {
        HomeStore store = store();
        PlayerListener listener = new PlayerListener(plugin, teleports, store, mock(SpawnCommands.class), new BackService(() -> config));
        when(player.hasPlayedBefore()).thenReturn(true);
        listener.onPreLogin(login());
        listener.dropUnfinishedLogins(System.currentTimeMillis() + 4 * 60_000L);
        when(server.getPlayer(id)).thenReturn(player);
        listener.onJoin(new org.bukkit.event.player.PlayerJoinEvent(player, ""));
        listener.dropUnfinishedLogins(System.currentTimeMillis() + 60 * 60_000L);
        assertTrue(store.cached(id), "a joined player is never dropped");

        // A login that takes longer than the limit, for example a large resource pack: the homes are read again.
        store.unload(id);
        when(server.getPlayer(id)).thenReturn(null);
        listener.onPreLogin(login());
        listener.dropUnfinishedLogins(System.currentTimeMillis() + 6 * 60_000L);
        assertFalse(store.cached(id));
        when(server.getPlayer(id)).thenReturn(player);
        listener.onJoin(new org.bukkit.event.player.PlayerJoinEvent(player, ""));
        assertTrue(store.cached(id));
        assertEquals(1, store.count(id));

        // The player connects again while the old connection is still open: it ends after the new login read the homes.
        listener.onPreLogin(login());
        listener.onQuit(new org.bukkit.event.player.PlayerQuitEvent(player, ""));
        assertFalse(store.cached(id));
        listener.onJoin(new org.bukkit.event.player.PlayerJoinEvent(player, ""));
        assertTrue(store.cached(id));
    }

    /** Paper turns its re-configuration API off for every plugin while one listens to PlayerLoginEvent. */
    @Test void nothingListensToPlayerLoginEvent() {
        for (java.lang.reflect.Method method : PlayerListener.class.getMethods())
            for (Class<?> parameter : method.getParameterTypes()) assertNotEquals("PlayerLoginEvent", parameter.getSimpleName());
    }

    @Test void protectedPlayersTakeNoDamageUntilTheyAttack() {
        Player other = mock(Player.class);
        org.bukkit.event.entity.EntityDamageByEntityEvent hit = mock(org.bukkit.event.entity.EntityDamageByEntityEvent.class);
        when(hit.getEntity()).thenReturn(player);
        when(hit.getDamager()).thenReturn(other);
        when(hit.getCause()).thenReturn(EntityDamageEvent.DamageCause.ENTITY_ATTACK);
        listener.onProtected(hit);
        verify(hit, never()).setCancelled(anyBoolean());
        when(teleports.anyProtected()).thenReturn(true);
        when(teleports.isProtected(player)).thenReturn(true);
        listener.onProtected(hit);
        verify(hit).setCancelled(true);
        verify(teleports).endProtection(other);
        for (EntityDamageEvent.DamageCause cause : new EntityDamageEvent.DamageCause[]{EntityDamageEvent.DamageCause.VOID, EntityDamageEvent.DamageCause.KILL}) {
            EntityDamageEvent event = mock(EntityDamageEvent.class);
            when(event.getEntity()).thenReturn(player);
            when(event.getCause()).thenReturn(cause);
            listener.onProtected(event);
            verify(event, never()).setCancelled(anyBoolean());
        }
    }

    @Test void aDeathAnotherPluginCancelledIsIgnored() throws Exception {
        org.bukkit.event.EventHandler handler = PlayerListener.class.getMethod("onDeath", org.bukkit.event.entity.PlayerDeathEvent.class)
                .getAnnotation(org.bukkit.event.EventHandler.class);
        assertTrue(handler.ignoreCancelled());
    }

    /** Folia throws when the bed is in a chunk that another region would have to load. */
    @Test void aBedInAnotherRegionDoesNotStopTheRespawn() {
        assertEquals(PlayerListener.RespawnPoint.NONE, PlayerListener.respawnPoint(player));
        when(player.getBedSpawnLocation()).thenThrow(new IllegalStateException("Cannot asynchronously load chunks"));
        assertEquals(PlayerListener.RespawnPoint.UNKNOWN, PlayerListener.respawnPoint(player));
    }
}
