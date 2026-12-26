package dev.dyhomes.storage;

import dev.dyhomes.model.Home;
import dev.dyhomes.model.SavedLocation;
import dev.dyhomes.model.Warp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** 1.3.0: homes, warps and spawn are written off the server thread without ever reading past a pending change. */
class BackgroundStorageTest {
    @TempDir File folder;
    private final Queue<Runnable> queued = new ArrayDeque<>();
    /** Holds background work until the test runs it, like a busy async scheduler. */
    private final Executor io = queued::add;
    private final UUID owner = UUID.randomUUID();
    private final SavedLocation spot = new SavedLocation("world", UUID.randomUUID(), 10.5, 64, -3.5, 90f, 0f);

    private void runQueued() {
        Runnable task;
        while ((task = queued.poll()) != null) task.run();
    }

    @Test void homesAreWrittenInTheBackgroundAndNeverReadPast() throws Exception {
        HomeStore store = new HomeStore(folder, Logger.getLogger("test"), io);
        File file = new File(folder, "homes/" + owner + ".yml");
        store.put(new Home(owner, "Base", spot, 1L));
        store.put(new Home(owner, "Farm", spot, 2L));
        assertFalse(file.exists(), "nothing is written on the calling thread");
        assertEquals(1, queued.size(), "two quick changes become one write");
        // The player leaves and joins again before the write ran: the pending change is read, not the old file.
        store.unload(owner);
        assertEquals(List.of("Base", "Farm"), store.homes(owner).stream().map(Home::name).toList());
        assertTrue(file.exists());
        runQueued();
        assertEquals(2, new HomeStore(folder, Logger.getLogger("test")).count(owner));
        store.remove(owner, "Base");
        store.remove(owner, "Farm");
        store.flush();
        assertFalse(file.exists(), "removing the last home deletes the file");
    }

    @Test void offlinePlayersHomesAreReadInTheBackground() throws Exception {
        new HomeStore(folder, Logger.getLogger("test")).put(new Home(owner, "Base", spot, 1L));
        HomeStore store = new HomeStore(folder, Logger.getLogger("test"), io);
        CompletableFuture<List<Home>> read = store.peekAsync(owner);
        assertFalse(read.isDone(), "the file is not read on the calling thread");
        runQueued();
        assertEquals("Base", read.join().get(0).name());
        assertFalse(store.cached(owner), "an offline player's homes are not kept");
        store.preload(owner);
        assertTrue(store.peekAsync(owner).isDone(), "homes in memory need no background read");
    }

    @Test void warpsAndSpawnAreWrittenInTheBackground() throws Exception {
        WarpStore warps = new WarpStore(folder, Logger.getLogger("test"), io);
        warps.put(new Warp("Shop", spot, null, 1L));
        List<Warp> first = warps.warps();
        assertSame(first, warps.warps(), "the sorted list is reused until a change");
        assertFalse(new File(folder, "warps.yml").exists());
        warps.flush();
        assertEquals("Shop", new WarpStore(folder, Logger.getLogger("test")).warp("shop").orElseThrow().name());
        warps.put(new Warp("Arena", spot, null, 2L));
        assertEquals(List.of("Arena", "Shop"), warps.warps().stream().map(Warp::name).toList());
        SpawnStore spawn = new SpawnStore(folder, Logger.getLogger("test"), io);
        spawn.set(spot);
        assertEquals(spot, spawn.spawn());
        runQueued();
        assertEquals(spot, new SpawnStore(folder, Logger.getLogger("test")).spawn());
    }

    @Test void sharedHomeGuestsAreFoundPerHome() {
        SharedHomeIndex index = new SharedHomeIndex(folder, Logger.getLogger("test"));
        UUID sam = UUID.randomUUID(), kim = UUID.randomUUID();
        Home base = new Home(owner, "Base", spot, 1L, false, null, Set.of(sam, kim));
        index.update(base, "Alex", true, id -> id.equals(sam) ? "Sam" : "Kim");
        index.update(new Home(owner, "Farm", spot, 1L, false, null, Set.of(sam)), "Alex", true, id -> "Sam");
        assertEquals(List.of("Kim", "Sam"), index.guestNames(owner, "base"));
        index.update(base.withInvite(kim, false), "Alex", true, id -> "Sam");
        assertEquals(List.of("Sam"), index.guestNames(owner, "Base"));
        assertTrue(index.sharedWith(kim).isEmpty());
        index.forget(owner, "Base");
        assertTrue(index.guestNames(owner, "Base").isEmpty());
        assertEquals(List.of("Alex:Farm"), index.sharedWith(sam).stream().map(SharedHomeIndex.Entry::shown).toList());
    }

    @Test void languagesAreCachedAndAutoAcceptIsSaved() {
        PlayerDataStore data = new PlayerDataStore(folder, Logger.getLogger("test"));
        assertNull(data.getLanguage(owner));
        data.setLanguage(owner, "DE");
        assertEquals("de", data.getLanguage(owner), "a change replaces the cached value");
        data.setLanguage(owner, "auto");
        assertNull(data.getLanguage(owner));
        assertFalse(data.tpaAuto(owner));
        data.setTpaAuto(owner, true);
        assertTrue(new PlayerDataStore(folder, Logger.getLogger("test")).tpaAuto(owner));
    }

    @Test void aNullTextDeletesTheFile() throws Exception {
        File file = new File(folder, "x.yml");
        DeferredWriter writer = new DeferredWriter(file, Logger.getLogger("test"), io);
        writer.submit(() -> "a: 1\n");
        writer.flush();
        assertTrue(file.exists());
        writer.submit(() -> null);
        runQueued();
        assertFalse(file.exists());
    }
}
