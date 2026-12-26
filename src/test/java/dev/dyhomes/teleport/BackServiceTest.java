package dev.dyhomes.teleport;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import dev.dyhomes.storage.BackStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BackServiceTest {
    @TempDir File folder;
    private final YamlConfiguration config = new YamlConfiguration();
    private final BackService back = new BackService(() -> config);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final World events = mock(World.class);
    private final UUID id = UUID.randomUUID();

    BackServiceTest() {
        when(player.getUniqueId()).thenReturn(id);
        when(world.getName()).thenReturn("world");
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(events.getName()).thenReturn("events");
        when(events.getUID()).thenReturn(UUID.randomUUID());
    }

    @Test void remembersWhereATeleportStartedButNotSmallMoves() {
        back.teleported(player, new Location(world, 0, 64, 0), new Location(world, 2, 64, 0));
        assertNull(back.last(id), "a two-block correction is not a place to go back to");
        back.teleported(player, new Location(world, 0, 64, 0), new Location(world, 500, 64, 0));
        assertEquals(0, back.last(id).x());
        back.died(player, new Location(world, 77, 64, 77));
        assertEquals(77, back.last(id).x(), "death replaces the last position");
    }

    @Test void ignoredTeleportsSwitchesAndWorldsAreRespected() {
        back.ignoreNext(id);
        back.teleported(player, new Location(world, 0, 64, 0), new Location(world, 500, 64, 0));
        assertNull(back.last(id), "the spawn teleport after joining is not remembered");
        config.set("back.disabled-worlds", List.of("EVENTS"));
        back.reload();
        back.teleported(player, new Location(events, 0, 64, 0), new Location(world, 500, 64, 0));
        assertNull(back.last(id));
        config.set("back.on-death", false);
        back.reload();
        back.died(player, new Location(world, 9, 64, 9));
        assertNull(back.last(id));
        back.teleported(player, new Location(world, 1, 64, 1), new Location(world, 500, 64, 0));
        assertNotNull(back.last(id));
        back.forget(id);
        assertNull(back.last(id));
    }

    @Test void positionsAreOnlyKeptAfterLeavingWhenAsked() {
        BackStore store = new BackStore(folder, Logger.getLogger("test"), null);
        BackService keeping = new BackService(() -> config, store);
        Location start = new Location(world, 10, 64, 20);
        keeping.died(player, start);
        keeping.quit(id);
        keeping.preload(id);
        assertNull(keeping.last(id), "off by default");
        assertFalse(new File(folder, "back").exists());

        config.set("back.keep-after-quit", true);
        keeping.reload();
        keeping.died(player, start);
        keeping.quit(id);
        assertNull(keeping.last(id), "not in memory while the player is away");
        keeping.preload(id);
        assertEquals(10, keeping.last(id).x());
        keeping.died(player, new Location(world, 30, 64, 20));
        keeping.saveAll(); // The server stops before anyone quits.
        BackService restarted = new BackService(() -> config, new BackStore(folder, Logger.getLogger("test"), null));
        restarted.preload(id);
        assertEquals(30, restarted.last(id).x(), "kept over a restart");
        restarted.preload(UUID.randomUUID());
    }
}
