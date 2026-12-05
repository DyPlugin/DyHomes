package dev.dyhomes.teleport;

import dev.dyhomes.DyHomes;
import dev.dyhomes.claim.ClaimAccess;
import dev.dyhomes.economy.EconomyService;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.rank.RankRules;
import dev.dyhomes.scheduler.Scheduler;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 1.3.0 teleport features: the warmup countdown, combat tags and worlds players cannot teleport out of. */
class TeleportFeaturesTest {
    private final YamlConfiguration config = new YamlConfiguration();
    private final DyHomes plugin = mock(DyHomes.class);
    private final MessageService messages = mock(MessageService.class);
    private final EconomyService economy = mock(EconomyService.class);
    private final Scheduler scheduler = mock(Scheduler.class);
    private final Player player = mock(Player.class);
    private final Player.Spigot spigot = mock(Player.Spigot.class);
    private final World world = mock(World.class);
    private final World arena = mock(World.class);
    private TeleportService service;
    private Location destination;

    @BeforeEach void setUp() {
        Server server = mock(Server.class);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getLogger("test"));
        when(server.getPluginManager()).thenReturn(mock(PluginManager.class));
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.spigot()).thenReturn(spigot);
        when(world.getName()).thenReturn("world");
        when(arena.getName()).thenReturn("Arena");
        when(player.getLocation()).thenAnswer(call -> new Location(world, 0.5, 64, 0.5));
        when(messages.get(any(), anyString(), anyMap())).thenAnswer(call -> call.getArgument(1));
        when(economy.withdraw(any(), anyDouble())).thenReturn(mock(EconomyService.Withdrawal.class));
        when(scheduler.run(any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(1).run();
            return null;
        });
        when(scheduler.runLater(any(), any(), anyLong())).thenReturn(mock(Scheduler.Task.class));
        when(scheduler.teleport(any(), any())).thenReturn(CompletableFuture.completedFuture(true));
        config.set("safety.enabled", false);
        config.set("warmup.seconds", 0);
        destination = new Location(world, 100.5, 70, 100.5);
        service = new TeleportService(plugin, messages, economy, mock(ClaimAccess.class), scheduler, new RankRules(() -> config));
    }

    @Test void theWarmupCountsDownEverySecondInTheActionBar() {
        config.set("warmup.seconds", 3);
        config.set("feedback.warmup-action-bar", true);
        service.reload();
        service.request(player, TeleportKind.WARP, "shop", destination, null, false);
        ArgumentCaptor<Runnable> step = ArgumentCaptor.forClass(Runnable.class);
        for (int second = 1; second <= 3; second++) {
            verify(scheduler, times(second)).runLater(eq(player), step.capture(), eq(20L));
            verify(scheduler, never()).teleport(any(), any());
            step.getValue().run();
        }
        verify(scheduler).teleport(player, destination);
        verify(messages, times(3)).get(eq(player), eq("teleport.warmup-action-bar"), anyMap());
        // Three seconds shown, then cleared once the teleport starts.
        verify(spigot, times(4)).sendMessage(eq(net.md_5.bungee.api.ChatMessageType.ACTION_BAR), any(net.md_5.bungee.api.chat.BaseComponent[].class));
    }

    @Test void withoutAnyDisplayTheWarmupIsOneTaskAsBefore() {
        config.set("warmup.seconds", 3);
        service.reload();
        service.request(player, TeleportKind.WARP, "shop", destination, null, false);
        verify(scheduler).runLater(eq(player), any(), eq(60L));
        verify(scheduler, never()).runLater(any(), any(), eq(20L));
    }

    @Test void aPlayerInCombatCannotTeleportUntilTheTagEnds() {
        service.tagCombat(player);
        assertFalse(service.combatEnabled(), "off by default");
        assertEquals(0, service.combatRemaining(player));
        config.set("combat.block-seconds", 10);
        service.reload();
        assertTrue(service.combatEnabled());
        service.tagCombat(player);
        assertTrue(service.combatRemaining(player) > 8);
        service.request(player, TeleportKind.HOME, "base", destination, null, false);
        verify(messages).send(eq(player), eq("teleport.combat"), anyMap());
        verify(scheduler, never()).teleport(any(), any());
        when(player.hasPermission("dyhomes.bypass.combat")).thenReturn(true);
        service.request(player, TeleportKind.WARP, "shop", destination, null, false);
        verify(scheduler).teleport(player, destination);
    }

    @Test void playersCannotTeleportOutOfBlockedWorlds() {
        config.set("teleport.blocked-worlds", List.of("arena"));
        service.reload();
        service.request(player, TeleportKind.SPAWN, null, destination, null, false);
        verify(scheduler).teleport(player, destination);
        when(player.getWorld()).thenReturn(arena);
        service.request(player, TeleportKind.SPAWN, null, destination, null, false);
        verify(messages).send(eq(player), eq("teleport.world-blocked"), anyMap());
        verify(scheduler, times(1)).teleport(any(), any());
        when(player.hasPermission("dyhomes.bypass.worlds")).thenReturn(true);
        service.request(player, TeleportKind.SPAWN, null, destination, null, false);
        verify(scheduler, times(2)).teleport(any(), any());
    }

    @Test void cooldownsArePerKindAndFollowAReload() {
        config.set("cooldown.back", 60);
        service.reload();
        service.request(player, TeleportKind.BACK, null, destination, null, false);
        assertTrue(service.cooldownRemaining(player, TeleportKind.BACK) > 55);
        assertEquals(0, service.cooldownRemaining(player, TeleportKind.HOME));
        when(player.hasPermission("dyhomes.bypass.cooldown")).thenReturn(true);
        assertEquals(0, service.cooldownRemaining(player, TeleportKind.BACK));
    }

    @Test void particleNamesAreReadWithoutCase() {
        assertEquals(Particle.PORTAL, TeleportService.particle("portal"));
        assertEquals(Particle.REVERSE_PORTAL, TeleportService.particle(" Reverse_Portal "));
        assertNull(TeleportService.particle("no_such_particle"));
        assertNull(TeleportService.particle(""));
    }
}
