package dev.dyhomes.lang;

import dev.dyhomes.DyHomes;
import dev.dyhomes.storage.PlayerDataStore;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Message texts are looked up once per language and path, and a reload brings edited files in. */
class MessageServiceTest {
    @TempDir File folder;

    @Test void textsAreCachedUntilAReload() throws Exception {
        DyHomes plugin = mock(DyHomes.class);
        YamlConfiguration config = new YamlConfiguration();
        config.set("language.default", "en");
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getDataFolder()).thenReturn(folder);
        when(plugin.getResource(anyString())).thenAnswer(call -> getClass().getClassLoader().getResourceAsStream(call.getArgument(0)));
        File english = new File(folder, "messages_en.yml");
        Files.writeString(english.toPath(), "back:\n  none: \"first\"\n");
        MessageService messages = new MessageService(plugin, new PlayerDataStore(folder, Logger.getLogger("test")));
        CommandSender console = mock(CommandSender.class);
        assertEquals("first", messages.get(console, "back.none"));
        assertTrue(messages.get(console, "back.disabled").contains("/back"), "missing keys come from the bundled file");
        Files.writeString(english.toPath(), "back:\n  none: \"second\"\n");
        assertEquals("first", messages.get(console, "back.none"), "read once, not on every message");
        messages.reload();
        assertEquals("second", messages.get(console, "back.none"));
        assertEquals("no.such.key", messages.get(console, "no.such.key"));
    }
}
