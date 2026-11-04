package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.scheduler.Scheduler;
import dev.dyhomes.storage.PlayerDataStore;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import dev.dyhomes.teleport.TpaService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TpaCommandsTest {
    @TempDir File folder;
    private final YamlConfiguration config = new YamlConfiguration();
    private final DyHomes plugin = mock(DyHomes.class);
    private final MessageService messages = mock(MessageService.class);
    private final TeleportService teleports = mock(TeleportService.class);
    private final PluginManager plugins = mock(PluginManager.class);
    private final World world = mock(World.class);
    private final TpaService tpa = new TpaService();
    private Player alex, sam;
    private TpaCommands commands;
    private org.mockito.MockedStatic<Bukkit> bukkit;

    @BeforeEach void setUp() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getPluginManager).thenReturn(plugins);
        when(plugin.getConfig()).thenReturn(config);
        Scheduler scheduler = mock(Scheduler.class);
        // Run scheduled work at once, as on a single-threaded server.
        when(scheduler.run(any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(1).run();
            return null;
        });
        when(plugin.scheduler()).thenReturn(scheduler);
        alex = player("Alex", new Location(world, 10, 64, 10));
        sam = player("Sam", new Location(world, -50, 70, 20));
        when(messages.get(any(), anyString())).thenReturn("x");
        commands = new TpaCommands(plugin, messages, teleports, tpa, new PlayerDataStore(folder, Logger.getLogger("test")));
    }

    @AfterEach void tearDown() {
        bukkit.close();
    }

    private Player player(String name, Location at) {
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn(name);
        when(player.getLocation()).thenAnswer(call -> at.clone());
        when(player.hasPermission(anyString())).thenReturn(true);
        when(player.canSee(any())).thenReturn(true);
        when(player.spigot()).thenThrow(new UnsupportedOperationException());
        bukkit.when(() -> Bukkit.getPlayerExact(name)).thenReturn(player);
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
        return player;
    }

    private void run(Player sender, String command, String... args) {
        Command cmd = mock(Command.class);
        when(cmd.getName()).thenReturn(command);
        commands.onCommand(sender, cmd, command, args);
    }

    @Test void tpaThenAcceptMovesTheSenderToTheTarget() {
        run(alex, "tpa", "Sam");
        verify(messages).send(eq(alex), eq("tpa.sent"), anyMap());
        verify(messages).send(eq(sam), eq("tpa.received"), anyMap());
        run(sam, "tpaccept");
        verify(teleports).request(eq(alex), eq(TeleportKind.TPA), eq("Sam"),
                argThat(location -> location.getBlockX() == -50 && location.getBlockZ() == 20), isNull(), eq(false), isNull());
        run(sam, "tpaccept");
        verify(messages).send(eq(sam), eq("tpa.none"), anyMap());
    }

    @Test void tpahereMovesTheTargetToTheSender() {
        run(alex, "tpahere", "Sam");
        run(sam, "tpaccept", "alex");
        verify(teleports).request(eq(sam), eq(TeleportKind.TPA), eq("Alex"),
                argThat(location -> location.getBlockX() == 10), isNull(), eq(false), isNull());
    }

    @Test void denyCancelAndToggleNeverTeleport() {
        run(alex, "tpa", "Sam");
        run(sam, "tpdeny");
        verify(messages).send(eq(alex), eq("tpa.denied"), anyMap());

        run(alex, "tpa", "Sam");
        run(alex, "tpacancel");
        verify(messages).send(eq(sam), eq("tpa.cancelled-by"), anyMap());
        run(sam, "tpaccept");

        run(sam, "tpatoggle");
        run(alex, "tpa", "Sam");
        verify(messages).send(eq(alex), eq("tpa.target-disabled"), anyMap());
        verify(teleports, never()).request(any(), any(), any(), any(), any(), anyBoolean(), any());
        assertFalse(new PlayerDataStore(folder, Logger.getLogger("test")).tpaAccepting(sam.getUniqueId()), "the choice is saved");
    }

    @Test void autoPassesTheCommandsToEssentialsWhenItIsInstalled() {
        when(plugins.isPluginEnabled("Essentials")).thenReturn(true);
        run(alex, "tpa", "Sam");
        bukkit.verify(() -> Bukkit.dispatchCommand(alex, "essentials:tpa Sam"));
        assertTrue(tpa.incoming(sam.getUniqueId(), System.currentTimeMillis()).isEmpty());

        config.set("tpa.enabled", true);
        run(alex, "tpa", "Sam");
        assertEquals(1, tpa.incoming(sam.getUniqueId(), System.currentTimeMillis()).size(), "true uses DyHomes even with EssentialsX");
    }

    @Test void offWithoutEssentialsSaysSo() {
        config.set("tpa.enabled", false);
        run(alex, "tpa", "Sam");
        verify(messages).send(alex, "tpa.disabled");
    }

    @Test void requestsExpireAndANewOneReplacesTheOld() {
        long now = 1_000_000L;
        assertEquals(TpaService.SendResult.SENT, tpa.send(alex.getUniqueId(), "Alex", sam.getUniqueId(), "Sam", TpaService.Direction.TO, 60_000, now));
        assertEquals(TpaService.SendResult.REPLACED, tpa.send(alex.getUniqueId(), "Alex", sam.getUniqueId(), "Sam", TpaService.Direction.HERE, 60_000, now));
        List<TpaService.Request> open = tpa.incoming(sam.getUniqueId(), now);
        assertEquals(1, open.size());
        assertEquals(TpaService.Direction.HERE, open.get(0).direction());
        assertTrue(tpa.incoming(sam.getUniqueId(), now + 61_000).isEmpty(), "expired");
        assertEquals(TpaService.SendResult.SELF, tpa.send(alex.getUniqueId(), "Alex", alex.getUniqueId(), "Alex", TpaService.Direction.TO, 60_000, now));
        tpa.send(alex.getUniqueId(), "Alex", sam.getUniqueId(), "Sam", TpaService.Direction.TO, 60_000, now);
        tpa.forget(sam.getUniqueId());
        assertTrue(tpa.incoming(sam.getUniqueId(), now).isEmpty(), "leaving drops requests sent to the player");
    }

    @Test void senderOnCooldownCannotSend() {
        when(teleports.cooldownRemaining(alex, TeleportKind.TPA)).thenReturn(30L);
        when(teleports.formatTime(alex, 30L)).thenReturn("30s");
        run(alex, "tpa", "Sam");
        verify(messages).send(eq(alex), eq("teleport.cooldown"), anyMap());
        assertTrue(tpa.incoming(sam.getUniqueId(), System.currentTimeMillis()).isEmpty());
    }
}
