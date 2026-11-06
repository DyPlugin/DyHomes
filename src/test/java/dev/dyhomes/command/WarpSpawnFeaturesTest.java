package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.model.Warp;
import dev.dyhomes.storage.SpawnStore;
import dev.dyhomes.storage.WarpStore;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 1.2.0 warp categories, per-warp price and permission, and per-world spawns. */
class WarpSpawnFeaturesTest {
    @TempDir File folder;
    private final YamlConfiguration config = new YamlConfiguration();
    private final DyHomes plugin = mock(DyHomes.class);
    private final MessageService messages = mock(MessageService.class);
    private final TeleportService teleports = mock(TeleportService.class);
    private final Server server = mock(Server.class);
    private final World world = world("world");
    private final World nether = world("world_nether");
    private final Player player = mock(Player.class);
    private final java.util.Set<String> granted = new java.util.HashSet<>(java.util.Set.of("dyhomes.warp", "dyhomes.spawn",
            "dyhomes.setwarp", "dyhomes.setspawn"));
    private MockedStatic<Bukkit> bukkit;

    private static World world(String name) {
        World world = mock(World.class);
        UUID id = UUID.randomUUID();
        when(world.getName()).thenReturn(name);
        when(world.getUID()).thenReturn(id);
        when(world.getSpawnLocation()).thenAnswer(call -> new Location(world, 100, 80, 100));
        return world;
    }

    @BeforeEach void setUp() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(anyString())).thenAnswer(call -> "world_nether".equalsIgnoreCase(call.getArgument(0)) ? nether : world);
        bukkit.when(() -> Bukkit.getWorld(any(UUID.class))).thenAnswer(call -> nether.getUID().equals(call.getArgument(0)) ? nether : world);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        when(plugin.maps()).thenReturn(mock(dev.dyhomes.map.MapService.class));
        when(server.getPluginManager()).thenReturn(mock(org.bukkit.plugin.PluginManager.class));
        when(server.getWorlds()).thenReturn(List.of(world, nether));
        when(server.getWorld(anyString())).thenAnswer(call -> switch (((String) call.getArgument(0)).toLowerCase()) {
            case "world" -> world;
            case "world_nether" -> nether;
            default -> null;
        });
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenAnswer(call -> new Location(world, 1, 64, 1));
        when(player.hasPermission(anyString())).thenAnswer(call -> granted.contains((String) call.getArgument(0)));
        when(player.spigot()).thenThrow(new UnsupportedOperationException());
        when(messages.get(any(), anyString())).thenAnswer(call -> switch ((String) call.getArgument(1)) {
            case "commands.warp" -> "/warp";
            case "commands.warps" -> "/warps";
            case "commands.spawn" -> "/spawn";
            case "words.force" -> "force";
            default -> "";
        });
        when(messages.get(any(), anyString(), anyMap())).thenReturn("");
    }

    @AfterEach void tearDown() {
        bukkit.close();
    }

    private static Command command(String name) {
        Command command = mock(Command.class);
        when(command.getName()).thenReturn(name);
        return command;
    }

    private SavedLocation at(World in, double x) {
        return SavedLocation.of(new Location(in, x, 64, 0));
    }

    @Test void warpsAreListedByCategory() throws Exception {
        WarpStore warps = new WarpStore(folder, Logger.getLogger("test"));
        warps.put(new Warp("Shop", at(world, 1), null, 1L).withCategory("Market"));
        warps.put(new Warp("Bank", at(world, 2), null, 1L).withCategory("market"));
        warps.put(new Warp("Arena", at(world, 3), null, 1L));
        WarpCommands commands = new WarpCommands(plugin, messages, warps, teleports);
        commands.onCommand(player, command("warps"), "warps", new String[0]);
        verify(messages).send(eq(player), eq("warps.categories"), argThat((Map<String, String> v) -> "1".equals(v.get("{count}"))));
        verify(messages).send(eq(player), eq("warps.uncategorized"), argThat((Map<String, String> v) -> "1".equals(v.get("{count}"))));
        commands.onCommand(player, command("warps"), "warps", new String[]{"MARKET"});
        verify(messages).send(eq(player), eq("warps.category-list"), argThat((Map<String, String> v) -> "2".equals(v.get("{count}"))));
        commands.onCommand(player, command("warps"), "warps", new String[]{"none"});
        verify(messages).send(eq(player), eq("warps.category-not-found"), anyMap());
        assertEquals(List.of("market"), commands.onTabComplete(player, command("warps"), "warps", new String[]{"m"}));
        config.set("warps.categories", false);
        commands.onCommand(player, command("warps"), "warps", new String[0]);
        verify(messages).send(eq(player), eq("warps.list"), argThat((Map<String, String> v) -> "3".equals(v.get("{count}"))));
    }

    @Test void setwarpSetsAndKeepsTheCategory() throws Exception {
        WarpStore warps = new WarpStore(folder, Logger.getLogger("test"));
        WarpCommands commands = new WarpCommands(plugin, messages, warps, teleports);
        commands.onCommand(player, command("setwarp"), "setwarp", new String[]{"Shop", "Market"});
        assertEquals("Market", warps.warp("shop").orElseThrow().category());
        verify(messages).send(eq(player), eq("warps.category-set"), anyMap());
        commands.onCommand(player, command("setwarp"), "setwarp", new String[]{"shop"});
        assertEquals("Market", warps.warp("shop").orElseThrow().category(), "moving keeps the category");
    }

    @Test void aWarpsOwnPriceAndPermissionApply() throws Exception {
        WarpStore warps = new WarpStore(folder, Logger.getLogger("test"));
        warps.put(new Warp("Shop", at(world, 1), null, 1L, null, 40.0, null));
        warps.put(new Warp("Vip", at(world, 2), null, 1L, null, null, "server.vip"));
        WarpCommands commands = new WarpCommands(plugin, messages, warps, teleports);
        commands.onCommand(player, command("warp"), "warp", new String[]{"shop"});
        verify(teleports).request(eq(player), eq(TeleportKind.WARP), eq("Shop"), any(), anyString(), eq(false), isNull(), eq(40.0));
        commands.onCommand(player, command("warp"), "warp", new String[]{"vip"});
        verify(messages).send(eq(player), eq("warps.not-found"), anyMap());
        granted.add("server.vip");
        commands.onCommand(player, command("warp"), "warp", new String[]{"vip"});
        verify(teleports).request(eq(player), eq(TeleportKind.WARP), eq("Vip"), any(), anyString(), eq(false));
        config.set("warps.custom-settings", false);
        commands.onCommand(player, command("warp"), "warp", new String[]{"shop"});
        verify(teleports).request(eq(player), eq(TeleportKind.WARP), eq("Shop"), any(), anyString(), eq(false));
    }

    @Test void perWorldSpawnsLeadToTheSpawnOfThePlayersWorld() throws Exception {
        SpawnStore spawns = new SpawnStore(folder, Logger.getLogger("test"));
        SpawnCommands commands = new SpawnCommands(plugin, messages, spawns, teleports);
        config.set("spawn.per-world", true);
        commands.onCommand(player, command("setspawn"), "setspawn", new String[0]);
        assertNotNull(spawns.worldSpawn("world"));
        assertNotNull(spawns.spawn(), "the first spawn also becomes the server spawn");
        when(player.getLocation()).thenAnswer(call -> new Location(nether, 5, 70, 5));
        when(player.getWorld()).thenReturn(nether);
        commands.onCommand(player, command("setspawn"), "setspawn", new String[0]);
        assertEquals("world", spawns.spawn().world(), "the server spawn stays");
        assertEquals(5, commands.spawnLocation(nether).getX());
        assertEquals(5, commands.respawnLocation(nether).getX());
        assertEquals(1, commands.spawnLocation(world).getX());
        commands.onCommand(player, command("spawn"), "spawn", new String[0]);
        verify(teleports).request(eq(player), eq(TeleportKind.SPAWN), isNull(), argThat(l -> l.getWorld() == nether), anyString(), eq(false));
        config.set("spawn.per-world", false);
        assertEquals(1, commands.spawnLocation(nether).getX(), "off: everyone goes to the server spawn");
    }

    @Test void spawnWorldIsForAdministratorsOnly() {
        SpawnStore spawns = new SpawnStore(folder, Logger.getLogger("test"));
        SpawnCommands commands = new SpawnCommands(plugin, messages, spawns, teleports);
        commands.onCommand(player, command("spawn"), "spawn", new String[]{"world_nether"});
        verify(teleports).request(eq(player), eq(TeleportKind.SPAWN), isNull(), argThat(l -> l.getWorld() == world), anyString(), eq(false));
        granted.add("dyhomes.spawn.world");
        commands.onCommand(player, command("spawn"), "spawn", new String[]{"world_nether", "force"});
        verify(teleports).request(eq(player), eq(TeleportKind.SPAWN), isNull(),
                argThat(l -> l.getWorld() == nether && l.getX() == 100.5), anyString(), eq(true));
        commands.onCommand(player, command("spawn"), "spawn", new String[]{"nowhere"});
        verify(messages).send(eq(player), eq("spawn.world-not-found"), anyMap());
        commands.onCommand(player, command("spawn"), "spawn", new String[]{"force"});
        verify(teleports).request(eq(player), eq(TeleportKind.SPAWN), isNull(), argThat(l -> l.getWorld() == world), anyString(), eq(true));
    }
}
