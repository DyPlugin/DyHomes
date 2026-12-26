package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.claim.ClaimAccess;
import dev.dyhomes.economy.EconomyService;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.model.Home;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.rank.RankRules;
import dev.dyhomes.scheduler.Scheduler;
import dev.dyhomes.storage.HomeStore;
import dev.dyhomes.storage.PublicHomeIndex;
import dev.dyhomes.storage.SharedHomeIndex;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 1.3.0 commands: /delhome confirmation, public and shared homes of offline owners read off the server thread, paged help. */
class CommandFeaturesTest {
    @TempDir File folder;
    private final YamlConfiguration config = new YamlConfiguration();
    private final DyHomes plugin = mock(DyHomes.class);
    private final MessageService messages = mock(MessageService.class);
    private final TeleportService teleports = mock(TeleportService.class);
    private final Server server = mock(Server.class);
    private final World world = mock(World.class);
    private final Scheduler scheduler = mock(Scheduler.class);
    private final Queue<Runnable> queued = new ArrayDeque<>();
    private Player alex, sam;
    private HomeStore homes;
    private PublicHomeIndex publicIndex;
    private HomeCommands commands;
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach void setUp() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(any(UUID.class))).thenReturn(world);
        bukkit.when(() -> Bukkit.getWorld(anyString())).thenReturn(world);
        bukkit.when(Bukkit::getOfflinePlayers).thenReturn(new OfflinePlayer[0]);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.maps()).thenReturn(mock(dev.dyhomes.map.MapService.class));
        when(plugin.getServer()).thenReturn(server);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        when(plugin.scheduler()).thenReturn(scheduler);
        when(scheduler.run(any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(1).run();
            return null;
        });
        when(server.getPluginManager()).thenReturn(mock(org.bukkit.plugin.PluginManager.class));
        when(world.getName()).thenReturn("world");
        when(world.getUID()).thenReturn(UUID.randomUUID());
        alex = player("Alex");
        sam = player("Sam");
        when(messages.get(any(), anyString())).thenAnswer(call -> switch ((String) call.getArgument(1)) {
            case "commands.home" -> "/home";
            case "commands.delhome" -> "/delhome";
            case "commands.phome" -> "/phome";
            case "words.force" -> "force";
            case "words.confirm" -> "confirm";
            case "commands.sethome" -> "/sethome";
            default -> "";
        });
        when(messages.get(any(), anyString(), anyMap())).thenAnswer(call -> call.getArgument(1));
        ClaimAccess claims = mock(ClaimAccess.class);
        when(claims.canSet(any(), any())).thenReturn(ClaimAccess.Result.ALLOWED);
        EconomyService economy = mock(EconomyService.class);
        when(economy.withdraw(any(), anyDouble())).thenReturn(mock(EconomyService.Withdrawal.class));
        homes = new HomeStore(folder, Logger.getLogger("test"), queued::add);
        publicIndex = new PublicHomeIndex(folder, Logger.getLogger("test"));
        commands = new HomeCommands(plugin, messages, homes, teleports, claims, economy, new RankRules(() -> config), publicIndex,
                new SharedHomeIndex(folder, Logger.getLogger("test")));
    }

    @AfterEach void tearDown() {
        bukkit.close();
    }

    private Player player(String name) {
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn(name);
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenAnswer(call -> new Location(world, 1.5, 64, 2.5));
        when(player.getEffectivePermissions()).thenReturn(java.util.Set.of());
        when(player.hasPermission(anyString())).thenAnswer(call -> !((String) call.getArgument(0)).startsWith("dyhomes.admin")
                && !((String) call.getArgument(0)).startsWith("dyhomes.bypass"));
        when(player.spigot()).thenThrow(new UnsupportedOperationException());
        bukkit.when(() -> Bukkit.getPlayerExact(name)).thenReturn(player);
        when(server.getPlayer(id)).thenReturn(player);
        return player;
    }

    private void run(Player sender, String name, String... args) {
        Command command = mock(Command.class);
        when(command.getName()).thenReturn(name);
        commands.onCommand(sender, command, name, args);
    }

    private void runQueued() {
        Runnable task;
        while ((task = queued.poll()) != null) task.run();
    }

    @Test void deleteConfirmationAsksFirstWhenTurnedOn() throws Exception {
        homes.put(new Home(alex.getUniqueId(), "Base", SavedLocation.of(new Location(world, 9, 64, 9)), 1L));
        homes.put(new Home(alex.getUniqueId(), "Farm", SavedLocation.of(new Location(world, 9, 64, 9)), 1L));
        run(alex, "delhome", "Farm");
        assertTrue(homes.home(alex.getUniqueId(), "Farm").isEmpty(), "off by default: deleted at once");
        config.set("homes.delete-confirm", true);
        run(alex, "delhome", "base");
        assertTrue(homes.home(alex.getUniqueId(), "Base").isPresent());
        verify(messages).send(eq(alex), eq("homes.delete-confirm"), argThat((Map<String, String> v) -> "/delhome Base confirm".equals(v.get("{command}"))));
        verify(messages).send(eq(alex), eq("homes.delete-confirm-hint"), anyMap()); // No chat components in this test.
        run(alex, "delhome", "base", "CONFIRM");
        assertTrue(homes.home(alex.getUniqueId(), "Base").isEmpty());
        verify(messages, times(2)).send(eq(alex), eq("homes.deleted"), anyMap());
        Command delhome = mock(Command.class);
        when(delhome.getName()).thenReturn("delhome");
        assertEquals(List.of("confirm"), commands.onTabComplete(alex, delhome, "delhome", new String[]{"base", "c"}));
    }

    @Test void anOfflineOwnersPublicHomeIsReadOffTheServerThread() throws Exception {
        UUID owner = UUID.randomUUID();
        Home base = new Home(owner, "Base", SavedLocation.of(new Location(world, 9, 64, 9)), 1L, true);
        new HomeStore(folder, Logger.getLogger("test")).put(base);
        publicIndex.update(base, "Kim", true);
        run(sam, "phome", "Kim:base");
        verify(teleports, never()).request(any(), any(), any(), any(), any(), anyBoolean(), any());
        runQueued();
        verify(scheduler).run(eq(sam), any());
        verify(teleports).request(eq(sam), eq(TeleportKind.HOME), eq("Kim:Base"), any(), eq("/phome Kim:Base force"), eq(false), eq(owner));
        assertFalse(homes.cached(owner), "the owner's homes are not kept in memory");
    }

    @Test void helpCommandsAreFoundInEveryStyle() {
        assertEquals("/home ", DyHomesCommand.helpCommand("&6/home [name] &8» &7Teleport to a home"));
        assertEquals("/homes ", DyHomesCommand.helpCommand("&6/homes &7- List your homes"));
        assertEquals("/dyhomes language ", DyHomesCommand.helpCommand("&6/dyhomes language <auto|en> &8» &7Change"));
        assertEquals("/tpkabul ", DyHomesCommand.helpCommand("&6/tpkabul [oyuncu] &7, &6/tpreddet [oyuncu] &8» &7Yanıtla"));
        assertEquals("/ev ", DyHomesCommand.helpCommand("&6/ev <oyuncu>:<ad> &8» &7Git"));
        assertNull(DyHomesCommand.helpCommand("&8&m      &r &6&lDyHomes &8» &fHelp"));
    }

    private void home(String name, String in) throws Exception {
        homes.put(new Home(alex.getUniqueId(), name, new SavedLocation(in, null, 9, 64, 9, 0f, 0f), 1L));
    }

    private double x(String name) {
        return homes.home(alex.getUniqueId(), name).orElseThrow().location().x();
    }

    @Test void movingAHomeAsksFirstWhenTurnedOn() throws Exception {
        home("Base", "world");
        run(alex, "sethome", "base");
        assertEquals(1.5, x("base"), "moves at once by default");
        home("Base", "world");
        config.set("homes.overwrite-confirm", true);
        run(alex, "sethome", "base");
        assertEquals(9, x("base"), "stays until confirmed");
        verify(messages).send(alex, "homes.overwrite-confirm", java.util.Map.of("{name}", "Base", "{command}", "/sethome Base confirm"));
        assertEquals(List.of("confirm"), commands.onTabComplete(alex, command("sethome"), "sethome", new String[]{"Base", "c"}));
        run(alex, "sethome", "Base", "onayla");
        assertEquals(1.5, x("base"));
        run(alex, "sethome", "New");
        assertTrue(homes.home(alex.getUniqueId(), "new").isPresent(), "a new home needs no question");
    }

    @Test void aWorldCanHaveItsOwnHomeLimit() throws Exception {
        config.set("homes.default-limit", 10);
        config.createSection("homes.world-limits", java.util.Map.of("WORLD", 1));
        home("Far", "world_nether");
        run(alex, "sethome", "One");
        run(alex, "sethome", "Two");
        assertTrue(homes.home(alex.getUniqueId(), "two").isEmpty());
        verify(messages).send(alex, "homes.world-limit", java.util.Map.of("{limit}", "1", "{world}", "world"));
        run(alex, "sethome", "Far");
        assertEquals("world_nether", homes.home(alex.getUniqueId(), "far").orElseThrow().location().world(), "moving a home in counts too");
        home("One", "world");
        run(alex, "sethome", "One");
        assertEquals(1.5, x("one"), "a home already in the world can move");
        when(alex.hasPermission("dyhomes.bypass.worlds")).thenReturn(true);
        run(alex, "sethome", "Two");
        assertTrue(homes.home(alex.getUniqueId(), "two").isPresent());
    }

    @Test void homesAndPublicHomesAreShownInPagesWhenAsked() throws Exception {
        for (String name : List.of("a", "b", "c", "d", "e")) home(name, "world");
        config.set("lists.page-size", 2);
        run(alex, "homes", "2");
        verify(messages).get(alex, "list.name", java.util.Map.of("{name}", "c"));
        verify(messages).get(alex, "list.name", java.util.Map.of("{name}", "d"));
        verify(messages, never()).get(alex, "list.name", java.util.Map.of("{name}", "a"));
        verify(messages).get(alex, "help.page", java.util.Map.of("{page}", "2", "{pages}", "3"));
        run(sam, "homes", "Alex", "3");
        verify(messages).send(sam, "general.no-permission"); // Another player's homes still need the permission.
        List<PublicHomeIndex.Entry> open = new ArrayList<>();
        for (int i = 1; i <= 5; i++) open.add(new PublicHomeIndex.Entry(alex.getUniqueId(), "Alex", "p" + i));
        publicIndex.replace(open);
        run(sam, "phomes", "alex", "3");
        verify(messages).get(sam, "list.name", java.util.Map.of("{name}", "Alex:p5"));
        verify(messages, never()).get(sam, "list.name", java.util.Map.of("{name}", "Alex:p4"));
        run(sam, "phomes", "1");
        verify(messages).get(sam, "list.name", java.util.Map.of("{name}", "Alex:p1"));
    }

    /** Tab completion runs on every key; searching every player who ever joined takes long on old servers. */
    @Test void tabCompletionNeverSearchesAllKnownPlayers() {
        when(sam.hasPermission("dyhomes.admin.others")).thenReturn(true);
        bukkit.when(Bukkit::getOnlinePlayers).thenAnswer(call -> List.of(sam));
        assertTrue(commands.onTabComplete(sam, command("home"), "home", new String[]{"Nobody:"}).isEmpty());
        bukkit.verify(Bukkit::getOfflinePlayers, never());
    }

    /** 1.3.0 kept every offline player's homes in memory when an import was repeated and found nothing new. */
    @Test void anImportLeavesNoOfflinePlayersInMemory() throws Exception {
        doAnswer(call -> {
            call.<Runnable>getArgument(0).run();
            return null;
        }).when(scheduler).runAsync(any());
        File plugins = new File(folder, "plugins"), users = new File(plugins, "Essentials/userdata");
        assertTrue(users.mkdirs());
        when(plugin.getDataFolder()).thenReturn(new File(plugins, "DyHomes"));
        UUID offline = UUID.randomUUID();
        java.nio.file.Files.writeString(new File(users, offline + ".yml").toPath(),
                "homes:\n  base:\n    world: world\n    world-name: world\n    x: 1.0\n    y: 64.0\n    z: 1.0\n    yaw: 0.0\n    pitch: 0.0\n");
        dev.dyhomes.storage.WarpStore warps = new dev.dyhomes.storage.WarpStore(folder, Logger.getLogger("test"));
        DyHomesCommand admin = new DyHomesCommand(plugin, messages, null, homes, warps,
                new dev.dyhomes.storage.SpawnStore(folder, Logger.getLogger("test")), publicIndex);
        CommandSender console = mock(CommandSender.class);
        when(console.hasPermission(anyString())).thenReturn(true);
        for (int run = 0; run < 2; run++) {
            admin.onCommand(console, command("dyhomes"), "dyhomes", new String[]{"import", "essentials"});
            assertFalse(homes.cached(offline), "run " + (run + 1));
        }
        assertEquals(1, homes.peek(offline).size());
    }

    private static Command command(String name) {
        Command command = mock(Command.class);
        when(command.getName()).thenReturn(name);
        return command;
    }

    @Test void helpIsPagedInGameAndWholeInTheConsole() {
        List<String> player = new ArrayList<>(List.of("header"));
        for (int i = 1; i <= 24; i++) player.add("&6/cmd" + i + " &8» &7line " + i);
        when(messages.getList(any(), eq("help.player"))).thenReturn(player);
        when(messages.getList(any(), eq("help.admin"))).thenReturn(List.of("admin header", "&6/setwarp &8» &7x"));
        when(sam.hasPermission("dyhomes.setwarp")).thenReturn(false);
        when(sam.hasPermission("dyhomes.setspawn")).thenReturn(false);
        DyHomesCommand help = new DyHomesCommand(plugin, messages, null, homes, null, null, publicIndex);
        Command command = mock(Command.class);
        when(command.getName()).thenReturn("dyhomes");
        help.onCommand(sam, command, "dyhomes", new String[]{"help", "9"});
        verify(sam).sendMessage("header");
        verify(sam).sendMessage("&6/cmd24 &8» &7line 24");
        verify(sam, never()).sendMessage("&6/cmd20 &8» &7line 20");
        verify(sam, never()).sendMessage("&6/setwarp &8» &7x"); // Only for those who may use it.
        CommandSender console = mock(CommandSender.class);
        when(console.hasPermission(anyString())).thenReturn(true);
        help.onCommand(console, command, "dyhomes", new String[0]);
        verify(console).sendMessage("&6/cmd1 &8» &7line 1");
        verify(console).sendMessage("&6/setwarp &8» &7x");
        verify(console, times(27)).sendMessage(anyString());
    }
}
