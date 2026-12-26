package dev.dyhomes;

import dev.dyhomes.lang.Language;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** Upgrading from 1.0.0-BETA: untouched stock texts follow the new version, edited ones are kept. */
class MessageUpgradeTest {
    private static YamlConfiguration resource(String name) {
        var stream = MessageUpgradeTest.class.getClassLoader().getResourceAsStream(name);
        assertNotNull(stream, name);
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }

    @Test void stockHelpIsUpdatedAndEditedTextsAreKept() {
        for (Language language : Language.values()) {
            YamlConfiguration current = resource(language.fileName());
            YamlConfiguration beta = resource("legacy/" + language.fileName().replace(".yml", "-1.0.0-BETA.yml"));
            YamlConfiguration installed = resource("legacy/" + language.fileName().replace(".yml", "-1.0.0-BETA.yml"));
            installed.set("homes.set", "custom text");
            assertTrue(DyHomes.copyMissing(current, installed, beta));
            assertEquals(current.getStringList("help.player"), installed.getStringList("help.player"), language + " help list");
            assertEquals(current.getString("import.usage"), installed.getString("import.usage"));
            assertEquals(current.getString("back.none"), installed.getString("back.none"), "new keys are added");
            assertEquals("custom text", installed.getString("homes.set"), "edited texts stay");
            assertEquals(current.getKeys(true), installed.getKeys(true));
        }
    }

    @Test void untouchedTextsOfEveryOlderReleaseUpgrade() {
        assertEquals(java.util.List.of("1.0.0-BETA", "1.0.0", "1.1.0", "1.2.0", "1.3.0"), DyHomes.LEGACY_VERSIONS);
        for (Language language : Language.values()) {
            YamlConfiguration current = resource(language.fileName());
            for (String version : DyHomes.LEGACY_VERSIONS) {
                YamlConfiguration stock = resource("legacy/" + language.fileName().replace(".yml", "-" + version + ".yml"));
                YamlConfiguration installed = resource("legacy/" + language.fileName().replace(".yml", "-" + version + ".yml"));
                installed.set("help.admin", java.util.List.of("my own admin help"));
                installed.set("homes.moved", "my own text");
                assertTrue(DyHomes.copyMissing(current, installed, stock), language + " " + version);
                assertEquals(current.getStringList("help.player"), installed.getStringList("help.player"), language + " " + version);
                assertEquals(java.util.List.of("my own admin help"), installed.getStringList("help.admin"), "edited help stays");
                assertEquals(current.getString("share.invited"), installed.getString("share.invited"), "new keys are added");
                assertEquals("my own text", installed.getString("homes.moved"), "edited texts stay");
                assertEquals(current.getString("warps.set-usage"), installed.getString("warps.set-usage"), "changed in 1.4.0");
                assertEquals(current.getKeys(true), installed.getKeys(true), language + " " + version);
            }
        }
    }
}
