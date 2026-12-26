package dev.dyhomes.storage;

import dev.dyhomes.model.Home;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.model.Warp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** 1.2.0 storage: descriptions, invitations, renaming, the shared homes list, warp settings, world spawns, deferred writes. */
class StorageFeaturesTest {
    @TempDir File folder;
    private final Logger logger = Logger.getLogger("test");
    private final UUID owner = UUID.randomUUID();
    private final UUID guest = UUID.randomUUID();
    private final SavedLocation spot = new SavedLocation("world", UUID.randomUUID(), 10.5, 64, -3.5, 90f, 0f);

    @Test void descriptionsAndInvitationsSurviveAReload() throws Exception {
        HomeStore store = new HomeStore(folder, logger);
        store.put(new Home(owner, "Base", spot, 1L).withDescription("My farm").withInvite(guest, true));
        Home read = new HomeStore(folder, logger).home(owner, "base").orElseThrow();
        assertEquals("My farm", read.description());
        assertEquals(Set.of(guest), read.invited());
        assertTrue(read.invites(guest));
        assertFalse(read.withInvite(guest, false).invites(guest));
        assertNull(read.withDescription("  ").description(), "a blank description is none");
    }

    @Test void renamingKeepsEverythingAndRefusesATakenName() throws Exception {
        HomeStore store = new HomeStore(folder, logger);
        store.put(new Home(owner, "base", spot, 1L, true).withInvite(guest, true));
        store.put(new Home(owner, "mine", spot, 2L));
        Home renamed = store.rename(owner, "BASE", "Castle");
        assertEquals("Castle", renamed.name());
        assertTrue(renamed.publicHome());
        assertTrue(renamed.invites(guest));
        assertTrue(store.home(owner, "base").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> store.rename(owner, "castle", "MINE"));
        assertEquals("CASTLE", store.rename(owner, "castle", "CASTLE").name(), "changing only the case works");
        assertNull(store.rename(owner, "missing", "x"));
        assertEquals(List.of("CASTLE", "mine"), new HomeStore(folder, logger).homes(owner).stream().map(Home::name).toList());
    }

    @Test void preloadReadsTheFileAheadOfTime() throws Exception {
        new HomeStore(folder, logger).put(new Home(owner, "base", spot, 1L));
        HomeStore store = new HomeStore(folder, logger);
        store.preload(owner);
        Files.delete(new File(folder, "homes/" + owner + ".yml").toPath());
        assertEquals(1, store.count(owner), "served from memory after the preload");
    }

    @Test void theSharedHomesListFollowsTheHomeAndSurvivesAReload() {
        SharedHomeIndex index = new SharedHomeIndex(folder, logger);
        assertFalse(index.loaded());
        Home home = new Home(owner, "Base", spot, 1L).withInvite(guest, true);
        index.update(home, "Alex", true, id -> "Sam");
        assertEquals("Alex:Base", index.sharedWith(guest).get(0).shown());
        assertEquals(List.of("Sam"), index.guestNames(owner, "base"));
        SharedHomeIndex reloaded = new SharedHomeIndex(folder, logger);
        assertTrue(reloaded.loaded());
        assertEquals(1, reloaded.sharedWith(guest).size());
        reloaded.update(home.withInvite(guest, false), "Alex", true, id -> null);
        assertTrue(reloaded.sharedWith(guest).isEmpty());
        reloaded.update(home, "Alex", true, id -> null);
        reloaded.forget(owner, "BASE");
        assertTrue(reloaded.sharedWith(guest).isEmpty(), "a renamed home is forgotten under its old name");
        reloaded.update(home, "Alex", false, id -> null);
        assertTrue(new SharedHomeIndex(folder, logger).sharedWith(guest).isEmpty());
    }

    @Test void warpCategoryPriceAndPermissionAreStoredAndKeptWhenMoved() throws Exception {
        WarpStore warps = new WarpStore(folder, logger);
        warps.put(new Warp("Shop", spot, null, 1L, "Market", 25.0, "vip.shop"));
        warps.put(new Warp("Arena", spot, null, 1L).withCategory("games"));
        warps.put(new Warp("Plain", spot, null, 1L));
        WarpStore reloaded = new WarpStore(folder, logger);
        Warp shop = reloaded.warp("shop").orElseThrow();
        assertEquals("Market", shop.category());
        assertEquals(25.0, shop.price());
        assertEquals("vip.shop", shop.permission());
        assertNull(reloaded.warp("plain").orElseThrow().category());
        assertEquals(List.of("games", "Market"), reloaded.categories());
        Warp moved = shop.withLocation(new SavedLocation("world", spot.worldId(), 0, 70, 0, 0f, 0f), owner, 5L);
        assertEquals("Market", moved.category());
        assertEquals(25.0, moved.price());
        assertNull(new Warp("x", spot, null, 1L, null, -3.0, " ").price(), "a negative price is ignored");
    }

    @Test void worldSpawnsAreStoredNextToTheServerSpawn() throws Exception {
        SpawnStore spawns = new SpawnStore(folder, logger);
        assertFalse(spawns.anySet());
        SavedLocation nether = new SavedLocation("world_nether", UUID.randomUUID(), 1, 70, 1, 0f, 0f);
        spawns.setWorld(nether);
        assertTrue(spawns.anySet());
        assertNull(spawns.spawn());
        spawns.set(spot);
        SpawnStore reloaded = new SpawnStore(folder, logger);
        assertEquals(spot, reloaded.spawn());
        assertEquals(nether, reloaded.worldSpawn("WORLD_NETHER"));
        assertNull(reloaded.worldSpawn("world_the_end"));
    }

    @Test void deferredWritesAreMergedAndNeverOutOfOrder() throws Exception {
        List<Runnable> queued = new ArrayList<>();
        Executor later = queued::add;
        File file = new File(folder, "players.yml");
        DeferredWriter writer = new DeferredWriter(file, logger, later);
        writer.submit(() -> "a: 1\n");
        writer.submit(() -> "a: 2\n");
        assertFalse(file.exists(), "nothing is written on the calling thread");
        assertEquals(1, queued.size(), "quick changes share one write");
        queued.get(0).run();
        assertEquals("a: 2\n", Files.readString(file.toPath()));
        writer.submit(() -> "a: 3\n");
        writer.flush();
        assertEquals("a: 3\n", Files.readString(file.toPath()));
        queued.get(1).run();
        assertEquals("a: 3\n", Files.readString(file.toPath()), "a flushed text is not written again or replaced");
    }

    @Test void playerDataWithAnExecutorIsWrittenLater() {
        List<Runnable> queued = new ArrayList<>();
        PlayerDataStore data = new PlayerDataStore(folder, logger, queued::add);
        data.setLanguage(owner, "de");
        assertNull(new PlayerDataStore(folder, logger).getLanguage(owner));
        queued.forEach(Runnable::run);
        assertEquals("de", new PlayerDataStore(folder, logger).getLanguage(owner));
    }

    @Test void thePublicListIsSharedUntilItChanges() {
        PublicHomeIndex index = new PublicHomeIndex(folder, logger);
        Home home = new Home(owner, "Shop", spot, 1L, true);
        index.update(home, "Alex", true);
        List<PublicHomeIndex.Entry> first = index.entries();
        assertSame(first, index.entries(), "the sorted list is reused");
        index.update(new Home(owner, "Farm", spot, 1L, true), "Alex", true);
        assertEquals(2, index.entries().size());
        assertThrows(UnsupportedOperationException.class, () -> index.entries().clear());
    }
}
