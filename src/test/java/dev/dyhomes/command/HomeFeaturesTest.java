package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.claim.ClaimAccess;
import dev.dyhomes.economy.EconomyService;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.model.Home;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.rank.RankRules;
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

/** 1.2.0 home commands: /renamehome, /homedesc, /homeinvite and /homeuninvite, and shared homes in /home and /homes. */
class HomeFeaturesTest {
    @TempDir File folder;
    private final YamlConfiguration config = new YamlConfiguration();
    private final DyHomes plugin = mock(DyHomes.class);
    private final MessageService messages = mock(MessageService.class);
    private final TeleportService teleports = mock(TeleportService.class);
    private final ClaimAccess claims = mock(ClaimAccess.class);
    private final EconomyService economy = mock(EconomyService.class);
    private final Server server = mock(Server.class);
    private final World world = mock(World.class);
    private Player alex, sam;
    private HomeStore homes;
    private PublicHomeIndex publicIndex;
    private SharedHomeIndex sharedIndex;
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
        when(server.getPluginManager()).thenReturn(mock(org.bukkit.plugin.PluginManager.class));
        when(world.getName()).thenReturn("world");
        when(world.getUID()).thenReturn(UUID.randomUUID());
        alex = player("Alex");
        sam = player("Sam");
        bukkit.when(Bukkit::getOnlinePlayers).thenAnswer(call -> List.of(alex, sam));
        when(messages.get(any(), anyString())).thenAnswer(call -> switch ((String) call.getArgument(1)) {
            case "commands.home" -> "/home";
            case "words.force" -> "force";
            default -> "";
        });
        when(messages.get(any(), anyString(), anyMap())).thenAnswer(call -> call.getArgument(1));
        when(claims.canSet(any(), any())).thenReturn(ClaimAccess.Result.ALLOWED);
        when(economy.withdraw(any(), anyDouble())).thenReturn(mock(EconomyService.Withdrawal.class));
        homes = new HomeStore(folder, Logger.getLogger("test"));
        publicIndex = new PublicHomeIndex(folder, Logger.getLogger("test"));
        sharedIndex = new SharedHomeIndex(folder, Logger.getLogger("test"));
        commands = new HomeCommands(plugin, messages, homes, teleports, claims, economy, new RankRules(() -> config), publicIndex, sharedIndex);
    }

    @AfterEach void tearDown() {
        bukkit.close();
    }

    private Player player(String name) {
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn(name);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenAnswer(call -> new Location(world, 1.5, 64, 2.5));
        when(player.getEffectivePermissions()).thenReturn(java.util.Set.of());
        when(player.hasPermission(anyString())).thenAnswer(call -> !((String) call.getArgument(0)).startsWith("dyhomes.admin")
                && !((String) call.getArgument(0)).startsWith("dyhomes.bypass"));
        when(player.canSee(any())).thenReturn(true);
        bukkit.when(() -> Bukkit.getPlayerExact(name)).thenReturn(player);
        when(server.getPlayer(id)).thenReturn(player);
        return player;
    }

    private void run(Player sender, String name, String... args) {
        Command command = mock(Command.class);
        when(command.getName()).thenReturn(name);
        commands.onCommand(sender, command, name, args);
    }

    private Home put(Player owner, String name) throws Exception {
        Home home = new Home(owner.getUniqueId(), name, SavedLocation.of(new Location(world, 9, 64, 9)), 1L);
        homes.put(home);
        return home;
    }

    @Test void anInvitedPlayerUsesTheHomeWithTheOwnersClaimAccess() throws Exception {
        put(alex, "Base");
        run(sam, "home", "Alex:base");
        verify(messages).send(sam, "general.no-permission");
        run(alex, "homeinvite", "Sam", "base");
        verify(messages).send(eq(alex), eq("share.invited"), anyMap());
        verify(messages).send(eq(sam), eq("share.invited-you"), anyMap());
        assertTrue(homes.home(alex.getUniqueId(), "base").orElseThrow().invites(sam.getUniqueId()));
        run(sam, "home", "alex:BASE");
        UUID owner = alex.getUniqueId();
        verify(teleports).request(eq(sam), eq(TeleportKind.HOME), eq("Alex:Base"), any(), eq("/home Alex:Base force"), eq(false),
                eq(owner));
        assertTrue(commands.onTabComplete(sam, command("home"), "home", new String[]{"al"}).contains("Alex:Base"));
        run(sam, "delhome", "Alex:base");
        verify(messages, times(2)).send(sam, "general.no-permission");
        assertTrue(homes.home(alex.getUniqueId(), "base").isPresent(), "a guest cannot delete the home");
    }

    @Test void uninvitingAndDeletingTakeTheHomeAway() throws Exception {
        put(alex, "Base");
        run(alex, "homeinvite", "Sam", "Base");
        run(alex, "homeinvite", "Sam", "Base");
        verify(messages).send(eq(alex), eq("share.already"), anyMap());
        run(alex, "homeuninvite", "Sam", "Base");
        verify(messages).send(eq(alex), eq("share.uninvited"), anyMap());
        assertTrue(sharedIndex.sharedWith(sam.getUniqueId()).isEmpty());
        run(sam, "home", "Alex:Base");
        verify(messages).send(sam, "general.no-permission");
        run(alex, "homeinvite", "Sam", "Base");
        run(alex, "delhome", "Base");
        assertTrue(sharedIndex.sharedWith(sam.getUniqueId()).isEmpty(), "a deleted home is no longer listed");
    }

    @Test void aHomeClosedBehindTheListIsNotVisited() throws Exception {
        Home base = put(alex, "Base");
        sharedIndex.update(base.withInvite(sam.getUniqueId(), true), "Alex", true, id -> "Sam");
        run(sam, "home", "Alex:Base");
        verify(messages).send(eq(sam), eq("homes.not-found"), anyMap());
        verify(teleports, never()).request(any(), any(), any(), any(), any(), anyBoolean(), any());
        assertTrue(sharedIndex.sharedWith(sam.getUniqueId()).isEmpty());
    }

    @Test void sharingRulesAndSwitch() throws Exception {
        put(alex, "Base");
        run(alex, "homeinvite", "Alex", "Base");
        verify(messages).send(alex, "share.self");
        run(alex, "homeinvite", "Nobody", "Base");
        verify(messages).send(eq(alex), eq("general.player-not-found"), anyMap());
        config.set("home-sharing.max-per-home", 1);
        Player kim = player("Kim");
        run(alex, "homeinvite", "Sam", "Base");
        run(alex, "homeinvite", "Kim", "Base");
        verify(messages).send(eq(alex), eq("share.limit"), anyMap());
        assertFalse(homes.home(alex.getUniqueId(), "Base").orElseThrow().invites(kim.getUniqueId()));
        config.set("home-sharing.enabled", false);
        run(alex, "homeinvite", "Kim", "Base");
        verify(messages).send(alex, "share.disabled");
        run(sam, "home", "Alex:Base");
        verify(messages).send(sam, "general.no-permission");
    }

    @Test void renamingKeepsPublicAndSharedHomes() throws Exception {
        put(alex, "Base");
        put(alex, "Farm");
        run(alex, "publichome", "Base");
        run(alex, "homeinvite", "Sam", "Base");
        run(alex, "renamehome", "base", "Farm");
        verify(messages).send(eq(alex), eq("homes.rename-exists"), anyMap());
        run(alex, "renamehome", "base", "bad.name");
        verify(messages).send(eq(alex), eq("homes.invalid-name"), anyMap());
        run(alex, "renamehome", "base", "Castle");
        verify(messages).send(eq(alex), eq("homes.renamed"), anyMap());
        Home castle = homes.home(alex.getUniqueId(), "castle").orElseThrow();
        assertTrue(castle.publicHome());
        assertEquals("Alex:Castle", publicIndex.entries().get(0).ownerName() + ":" + publicIndex.entries().get(0).home());
        assertEquals("Alex:Castle", sharedIndex.sharedWith(sam.getUniqueId()).get(0).shown());
        config.set("homes.rename", false);
        run(alex, "renamehome", "castle", "Keep");
        verify(messages).send(alex, "homes.rename-disabled");
        run(alex, "renamehome", "castle");
        assertTrue(homes.home(alex.getUniqueId(), "castle").isPresent());
    }

    @Test void descriptionsAreCleanedLimitedAndShownOnHover() throws Exception {
        put(alex, "Base");
        run(alex, "homedesc", "base", "&cMy", "  big", "farm");
        assertEquals("My big farm", homes.home(alex.getUniqueId(), "base").orElseThrow().description());
        verify(messages).send(eq(alex), eq("homes.description-set"), anyMap());
        config.set("homes.descriptions.max-length", 5);
        run(alex, "homedesc", "base", "far", "too", "long");
        verify(messages).send(eq(alex), eq("homes.description-too-long"), anyMap());
        run(alex, "homedesc", "base");
        assertNull(homes.home(alex.getUniqueId(), "base").orElseThrow().description());
        verify(messages).send(eq(alex), eq("homes.description-cleared"), anyMap());
        config.set("homes.descriptions.enabled", false);
        run(alex, "homedesc", "base", "x");
        verify(messages).send(alex, "homes.description-disabled");
        assertEquals("ab c", HomeCommands.description("&la§rb   c "));
    }

    @Test void homesListsTheHomesSharedWithYou() throws Exception {
        put(alex, "Base");
        run(alex, "homeinvite", "Sam", "Base");
        when(sam.spigot()).thenThrow(new UnsupportedOperationException());
        run(sam, "homes");
        verify(messages).send(eq(sam), eq("homes.none"), anyMap());
        verify(messages).send(eq(sam), eq("homes.shared-list"), argThat((Map<String, String> values) -> "1".equals(values.get("{count}"))));
    }

    private static Command command(String name) {
        Command command = mock(Command.class);
        when(command.getName()).thenReturn(name);
        return command;
    }
}
