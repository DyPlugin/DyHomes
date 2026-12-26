package dev.dyhomes.listener;

import dev.dyhomes.DyHomes;
import dev.dyhomes.command.SpawnCommands;
import dev.dyhomes.model.Home;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.scheduler.Scheduler;
import dev.dyhomes.storage.HomeStore;
import dev.dyhomes.storage.SpawnStore;
import dev.dyhomes.teleport.BackService;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.File;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 1.3.0 listener features: combat tags, spawn on every join, respawning at home and /back after DyHomes' own teleports. */
class PlayerFeaturesTest {
    @TempDir File folder;
    private final YamlConfiguration config = new YamlConfiguration();
    private final DyHomes plugin = mock(DyHomes.class);
    private final TeleportService teleports = mock(TeleportService.class);
    private final SpawnCommands spawn = mock(SpawnCommands.class);
    private final SpawnStore spawns = mock(SpawnStore.class);
    private final Player player = mock(Player.class);
    private final Player other = mock(Player.class);
    private final World world = mock(World.class);
    private final UUID id = UUID.randomUUID();
    private HomeStore homes;
    private BackService back;
    private PlayerListener listener;
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach void setUp() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(any(UUID.class))).thenReturn(world);
        bukkit.when(() -> Bukkit.getWorld(anyString())).thenReturn(world);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.spawnStore()).thenReturn(spawns);
        Scheduler scheduler = mock(Scheduler.class);
        when(scheduler.runLater(any(), any(), anyLong())).thenAnswer(call -> {
            call.<Runnable>getArgument(1).run();
            return null;
        });
        when(scheduler.run(any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(1).run();
            return null;
        });
        when(plugin.scheduler()).thenReturn(scheduler);
        when(teleports.safe(any())).thenReturn(true);
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(other.getUniqueId()).thenReturn(UUID.randomUUID());
        when(world.getName()).thenReturn("world");
        when(world.getUID()).thenReturn(UUID.randomUUID());
        homes = new HomeStore(folder, Logger.getLogger("test"));
        back = new BackService(() -> config);
        listener = new PlayerListener(plugin, teleports, homes, spawn, back);
    }

    @AfterEach void tearDown() {
        bukkit.close();
    }

    private EntityDamageByEntityEvent hit(org.bukkit.entity.Entity damager, org.bukkit.entity.Entity victim) {
        EntityDamageByEntityEvent event = mock(EntityDamageByEntityEvent.class);
        when(event.getDamager()).thenReturn(damager);
        when(event.getEntity()).thenReturn(victim);
        return event;
    }

    @Test void fightsBetweenPlayersTagBothAndMobsOnlyWhenAsked() {
        listener.onCombat(hit(other, player));
        verify(teleports, never()).tagCombat(any());
        when(teleports.combatEnabled()).thenReturn(true);
        listener.onCombat(hit(other, player));
        verify(teleports).tagCombat(player);
        verify(teleports).tagCombat(other);
        Arrow arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn(other);
        listener.onCombat(hit(arrow, player));
        verify(teleports, times(2)).tagCombat(player);
        Zombie zombie = mock(Zombie.class);
        listener.onCombat(hit(zombie, player));
        verify(teleports, times(2)).tagCombat(player);
        config.set("combat.players-only", false);
        listener.reload();
        listener.onCombat(hit(zombie, player));
        verify(teleports, times(3)).tagCombat(player);
        listener.onCombat(hit(player, zombie));
        verify(teleports, times(5)).tagCombat(any()); // The player hitting a mob is no fight between players.
        verify(teleports, times(2)).tagCombat(other);
    }

    @Test void spawnOnEveryJoinIsOffByDefaultAndCanBeSkipped() {
        Location spawnPoint = new Location(world, 0.5, 80, 0.5);
        when(player.hasPlayedBefore()).thenReturn(true);
        when(spawns.anySet()).thenReturn(true);
        when(spawn.spawnLocation(world)).thenReturn(spawnPoint);
        when(teleports.teleportNow(any(), any())).thenReturn(CompletableFuture.completedFuture(true));
        PlayerJoinEvent join = new PlayerJoinEvent(player, "");
        listener.onJoin(join);
        verify(teleports, never()).teleportNow(any(), any());
        config.set("spawn.on-join", true);
        when(player.hasPermission("dyhomes.bypass.spawn-on-join")).thenReturn(true);
        listener.onJoin(join);
        verify(teleports, never()).teleportNow(any(), any());
        when(player.hasPermission("dyhomes.bypass.spawn-on-join")).thenReturn(false);
        listener.onJoin(join);
        verify(teleports).teleportNow(player, spawnPoint);
    }

    @Test void theNextRealTeleportIsRememberedAfterDyHomesMovedThePlayer() {
        // On Folia DyHomes' own teleport fires no event; the ignore mark must not swallow the next teleport.
        config.set("spawn.on-join", true);
        when(player.hasPlayedBefore()).thenReturn(true);
        when(spawns.anySet()).thenReturn(true);
        when(spawn.spawnLocation(world)).thenReturn(new Location(world, 0.5, 80, 0.5));
        when(teleports.teleportNow(any(), any())).thenReturn(CompletableFuture.completedFuture(true));
        listener.onJoin(new PlayerJoinEvent(player, ""));
        back.teleported(player, new Location(world, 0, 64, 0), new Location(world, 500, 64, 0));
        assertNotNull(back.last(id), "the home teleport after joining is a place to go back to");
    }

    @Test void playersRespawnAtTheirHomeWhenAsked() throws Exception {
        homes.put(new Home(id, "home", new SavedLocation("world", null, 50.5, 70, 50.5, 0f, 0f), 1L));
        PlayerRespawnEvent event = mock(PlayerRespawnEvent.class);
        when(event.getPlayer()).thenReturn(player);
        listener.onRespawn(event);
        verify(event, never()).setRespawnLocation(any());
        config.set("spawn.respawn-at-home", true);
        listener.onRespawn(event);
        verify(event).setRespawnLocation(argThat(location -> location.getBlockX() == 50 && location.getBlockY() == 70));
        when(event.isBedSpawn()).thenReturn(true);
        listener.onRespawn(event);
        verify(event, times(1)).setRespawnLocation(any());
    }

    /** 1.3.0 respawned players in lava at their home, where they died again. */
    @Test void anUnsafeHomeIsNotARespawnPoint() throws Exception {
        homes.put(new Home(id, "home", new SavedLocation("world", null, 50.5, 70, 50.5, 0f, 0f), 1L));
        config.set("spawn.respawn-at-home", true);
        Location spawnPoint = new Location(world, 0.5, 80, 0.5);
        when(spawns.anySet()).thenReturn(true);
        when(spawn.respawnLocation(any())).thenReturn(spawnPoint);
        when(teleports.safe(any())).thenReturn(false);
        when(teleports.teleportNow(any(), any())).thenReturn(CompletableFuture.completedFuture(true));
        PlayerRespawnEvent event = mock(PlayerRespawnEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getRespawnLocation()).thenReturn(new Location(world, 5, 64, 5));
        listener.onRespawn(event);
        verify(event, never()).setRespawnLocation(argThat(location -> location.getBlockX() == 50));
        // Folia moves the player after the respawn and checks the home on the thread that owns it.
        when(teleports.checkSafe(any())).thenReturn(CompletableFuture.completedFuture(false));
        listener.moveAfterRespawn(player, world);
        verify(teleports).teleportNow(player, spawnPoint);
        when(teleports.checkSafe(any())).thenReturn(CompletableFuture.completedFuture(true));
        listener.moveAfterRespawn(player, world);
        verify(teleports).teleportNow(eq(player), argThat(location -> location.getBlockX() == 50));
    }

    @Test void aHomeInALostClaimIsNotARespawnPoint() throws Exception {
        homes.put(new Home(id, "base", new SavedLocation("world", null, 50.5, 70, 50.5, 0f, 0f), 1L));
        config.set("spawn.respawn-at-home", true);
        dev.dyhomes.claim.ClaimAccess claims = mock(dev.dyhomes.claim.ClaimAccess.class);
        when(plugin.claims()).thenReturn(claims);
        when(claims.canUse(any(), any())).thenReturn(dev.dyhomes.claim.ClaimAccess.Result.DENIED);
        assertNull(listener.respawnHome(player));
        when(claims.canUse(any(), any())).thenReturn(dev.dyhomes.claim.ClaimAccess.Result.ALLOWED);
        assertEquals(50, listener.respawnHome(player).getBlockX(), "the only home counts when none is named home");
    }
}
