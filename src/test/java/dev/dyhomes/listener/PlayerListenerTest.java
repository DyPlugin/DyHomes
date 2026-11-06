package dev.dyhomes.listener;

import dev.dyhomes.DyHomes;
import dev.dyhomes.command.SpawnCommands;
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
}
