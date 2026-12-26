package dev.dyhomes.update;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerTest {
    /** Paper 26.x reports its build number too; 1.3.0 asked Modrinth for "26.4.1.build.90" and never found a release. */
    @Test void gameVersionLeavesOutPapersBuildNumber() {
        assertEquals("1.20.4", ModrinthUpdateChecker.gameVersion("1.20.4-R0.1-SNAPSHOT"));
        assertEquals("1.20", ModrinthUpdateChecker.gameVersion("1.20-R0.1-SNAPSHOT"));
        assertEquals("26.4.1", ModrinthUpdateChecker.gameVersion("26.4.1.build.90-beta"));
        assertEquals("26.4", ModrinthUpdateChecker.gameVersion("26.4.build.53-alpha"));
        assertEquals("26.4", ModrinthUpdateChecker.gameVersion("26.4-R0.1-SNAPSHOT"));
    }

    @Test void theNewestReleaseForThisServerIsFound() {
        String json = """
                [{"id":"a1","version_number":"1.4.0","version_type":"release","game_versions":["26.4.1"],"loaders":["paper"]},
                 {"id":"b2","version_number":"1.5.0","version_type":"release","game_versions":["26.4.1"],"loaders":["spigot"]},
                 {"id":"c3","version_number":"1.3.0","version_type":"release","game_versions":["26.4.1"],"loaders":["paper"]}]""";
        String game = ModrinthUpdateChecker.gameVersion("26.4.1.build.90-beta");
        assertEquals("1.4.0", ModrinthUpdateChecker.selectRelease(json, game, "paper").orElseThrow().version());
    }
}
