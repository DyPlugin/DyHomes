package dev.dyhomes.command;

import dev.dyhomes.DyHomes;
import dev.dyhomes.lang.MessageService;
import dev.dyhomes.listener.WarpSignListener;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.model.Warp;
import dev.dyhomes.storage.WarpStore;
import dev.dyhomes.teleport.TeleportKind;
import dev.dyhomes.teleport.TeleportService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.SignSide;
import org.bukkit.command.Command;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** lists.page-size for /warps and warps.signs. */
class PagingAndWarpSignTest {
    @TempDir File folder;
    private final YamlConfiguration config = new YamlConfiguration();
    private final DyHomes plugin = mock(DyHomes.class);
    private final MessageService messages = mock(MessageService.class);
    private final TeleportService teleports = mock(TeleportService.class);
    private final World world = mock(World.class);
    private final Player player = mock(Player.class);
    private final Set<String> granted = new HashSet<>(Set.of("dyhomes.warp"));
    private WarpStore warps;
    private WarpCommands commands;
    private WarpSignListener signs;
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach void setUp() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(anyString())).thenReturn(world);
        when(plugin.getConfig()).thenReturn(config);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.hasPermission(anyString())).thenAnswer(call -> granted.contains((String) call.getArgument(0)));
        when(player.spigot()).thenThrow(new UnsupportedOperationException()); // Lists and footers arrive as plain text.
        when(messages.get(any(), anyString())).thenAnswer(call -> call.getArgument(1));
        when(messages.get(any(), anyString(), anyMap())).thenAnswer(call -> call.getArgument(1) + " " + new java.util.TreeMap<>(call.<Map<String, String>>getArgument(2)));
        warps = new WarpStore(folder, Logger.getLogger("test"));
        commands = new WarpCommands(plugin, messages, warps, teleports);
        signs = new WarpSignListener(plugin, messages, warps, commands);
    }

    @AfterEach void tearDown() {
        bukkit.close();
    }

    private void warp(String name, String category) throws Exception {
        Warp warp = new Warp(name, new SavedLocation("world", null, 1, 64, 1, 0f, 0f), null, 1L);
        warps.put(category == null ? warp : warp.withCategory(category));
    }

    private void warps(String... args) {
        Command command = mock(Command.class);
        when(command.getName()).thenReturn("warps");
        clearInvocations(player);
        commands.onCommand(player, command, "warps", args);
    }

    private void shows(String names, String page) {
        verify(player).sendMessage("list.names {{names}=" + names + "}");
        if (page == null) verify(player, never()).sendMessage(startsWith("help.page"));
        else verify(player).sendMessage("help.page " + page);
    }

    @Test void warpsAreShownInPagesWhenAsked() throws Exception {
        for (String name : List.of("a", "b", "c", "d", "e")) warp(name, null);
        warps();
        shows("a, b, c, d, e", null);
        config.set("lists.page-size", 2);
        warps();
        shows("a, b", "{{pages}=3, {page}=1}");
        warps("3");
        shows("e", "{{pages}=3, {page}=3}");
        warps("99");
        shows("e", "{{pages}=3, {page}=3}");
        warp("f", "Market");
        warp("g", "Market");
        warp("h", "Market");
        warps("market", "2");
        shows("h", "{{pages}=2, {page}=2}");
        warps("2");
        shows("c, d", "{{pages}=3, {page}=2}");
        warp("i", "2");
        warps("2");
        shows("i", null); // A category with that name wins.
    }

    private SignChangeEvent write(String... lines) {
        String[] text = {"", "", "", ""};
        System.arraycopy(lines, 0, text, 0, lines.length);
        SignChangeEvent event = new SignChangeEvent(mock(Block.class), player, text);
        signs.onSignChange(event);
        return event;
    }

    @Test void writingAWarpSignNeedsThePermissionAndAWarp() throws Exception {
        warp("Shop", null);
        granted.add("dyhomes.warpsign");
        assertEquals("[warp]", write("[warp]", "shop").getLine(0), "off by default");
        config.set("warps.signs", true);
        signs.reload();
        SignChangeEvent done = write("&1[Warp]", " shop ");
        assertFalse(done.isCancelled());
        assertEquals("\u00a71[Warp]", done.getLine(0));
        assertEquals("Shop", done.getLine(1));
        assertTrue(write("[Warp]", "nowhere").isCancelled());
        verify(messages).send(player, "warps.not-found", Map.of("{name}", "nowhere"));
        assertTrue(write("[Warp]").isCancelled());
        verify(messages).send(player, "warps.sign-usage");
        granted.remove("dyhomes.warpsign");
        assertTrue(write("\u00a71[Warp]", "Shop").isCancelled());
        verify(messages).send(player, "general.no-permission");
        assertFalse(write("Hello", "Shop").isCancelled());
    }

    private PlayerInteractEvent click(String title, EquipmentSlot hand) {
        Sign sign = mock(Sign.class);
        SignSide side = mock(SignSide.class);
        when(side.getLine(0)).thenReturn(title);
        when(side.getLine(1)).thenReturn("Shop");
        when(sign.getTargetSide(player)).thenReturn(side);
        Block block = mock(Block.class);
        when(block.getType()).thenReturn(Material.OAK_WALL_SIGN);
        when(block.getState()).thenReturn(sign);
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(event.getHand()).thenReturn(hand);
        when(event.getClickedBlock()).thenReturn(block);
        when(event.getPlayer()).thenReturn(player);
        signs.onClick(event);
        return event;
    }

    private void teleported(int times) {
        verify(teleports, times(times)).request(eq(player), eq(TeleportKind.WARP), eq("Shop"), any(), anyString(), eq(false));
    }

    @Test void aRightClickRunsTheWarpCommand() throws Exception {
        warp("Shop", null);
        click("\u00a71[Warp]", EquipmentSlot.HAND);
        teleported(0); // Off by default.
        config.set("warps.signs", true);
        signs.reload();
        verify(click("[Warp]", EquipmentSlot.HAND), never()).setCancelled(anyBoolean());
        teleported(0); // Typed by a player while signs were off.
        verify(click("\u00a71[Warp]", EquipmentSlot.HAND)).setCancelled(true);
        teleported(1);
        verify(click("\u00a71[Warp]", EquipmentSlot.OFF_HAND)).setCancelled(true);
        teleported(1);
        when(player.isSneaking()).thenReturn(true);
        click("\u00a71[Warp]", EquipmentSlot.HAND);
        teleported(2);
        granted.add("dyhomes.warpsign");
        verify(click("\u00a71[Warp]", EquipmentSlot.HAND), never()).setCancelled(anyBoolean());
        teleported(2); // Sneaking with the permission edits the sign.
        when(player.isSneaking()).thenReturn(false);
        granted.remove("dyhomes.warp");
        click("\u00a71[Warp]", EquipmentSlot.HAND);
        teleported(2);
        verify(messages).send(player, "general.no-permission");
    }
}
