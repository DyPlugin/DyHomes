package dev.dyhomes.storage;

import dev.dyhomes.model.Home;
import dev.dyhomes.model.SavedLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** A file that cannot be written (full disk, locked by a backup) must not cost a player their homes. */
class FailedWriteTest {
    @TempDir File folder;
    private final Logger logger = Logger.getLogger("test");
    private final Queue<Runnable> queued = new ArrayDeque<>();
    private final UUID owner = UUID.randomUUID();
    private final SavedLocation spot = new SavedLocation("world", UUID.randomUUID(), 10.5, 64, -3.5, 90f, 0f);

    private void runQueued() {
        Runnable task;
        while ((task = queued.poll()) != null) task.run();
    }

    /** 1.3.0 dropped the change after one failed write; the home was gone once its owner left. */
    @Test void aHomeThatCouldNotBeSavedIsKeptAndSavedLater() throws Exception {
        File blocked = new File(folder, "homes");
        assertTrue(blocked.createNewFile()); // A file where the folder should be: every write fails.
        HomeStore store = new HomeStore(folder, logger, queued::add);
        store.put(new Home(owner, "Base", spot, 1L));
        runQueued();
        assertTrue(queued.isEmpty(), "a failed write is not repeated in a loop");
        store.unload(owner); // The player leaves and comes back.
        assertEquals(List.of("Base"), store.homes(owner).stream().map(Home::name).toList());
        assertFalse(store.locked(owner));
        assertFalse(store.flush(), "still impossible");
        Files.delete(blocked.toPath());
        store.retry();
        runQueued();
        assertEquals(1, new HomeStore(folder, logger).count(owner));
        store.retry();
        assertTrue(queued.isEmpty(), "nothing left to retry");
        assertTrue(store.flush());
    }

    @Test void theNewestChangeIsWrittenAfterAFailure() throws Exception {
        File blocked = new File(folder, "homes");
        assertTrue(blocked.createNewFile());
        HomeStore store = new HomeStore(folder, logger, queued::add);
        store.put(new Home(owner, "Base", spot, 1L));
        runQueued();
        Files.delete(blocked.toPath());
        store.put(new Home(owner, "Farm", spot, 2L));
        runQueued();
        assertEquals(2, new HomeStore(folder, logger).count(owner));
    }

    @Test void aReloadKeepsChangesThatAreNotOnDisk() throws Exception {
        File file = new File(folder, "warps.yml");
        assertTrue(new File(file, "x").mkdirs()); // A folder with that name that is not empty: the file cannot be replaced.
        WarpStore warps = new WarpStore(folder, logger, queued::add);
        Files.delete(new File(file, "x").toPath());
        Files.delete(file.toPath());
        warps.reload();
        assertTrue(new File(file, "x").mkdirs());
        warps.put(new dev.dyhomes.model.Warp("Shop", spot, null, 1L));
        runQueued();
        warps.reload();
        assertTrue(warps.warp("shop").isPresent());
    }

    @Test void anImportUsesOneIndexWriteForAllHomes() {
        PublicHomeIndex index = new PublicHomeIndex(folder, logger, queued::add);
        List<PublicHomeIndex.Entry> entries = new ArrayList<>();
        for (int i = 0; i < 500; i++) entries.add(new PublicHomeIndex.Entry(UUID.randomUUID(), "P" + i, "home"));
        index.addAll(entries);
        assertEquals(1, queued.size());
        runQueued();
        assertEquals(500, new PublicHomeIndex(folder, logger).entries().size());
    }

    /** The server's async scheduler starts a thread per task; an import of 5000 players started 5000 of them. */
    @Test void backgroundWorkUsesAFewThreads() throws Exception {
        ExecutorService threads = Executors.newCachedThreadPool();
        try {
            AtomicInteger started = new AtomicInteger(), running = new AtomicInteger(), most = new AtomicInteger();
            IoQueue queue = new IoQueue(task -> {
                started.incrementAndGet();
                threads.execute(task);
            }, 2, logger);
            CountDownLatch done = new CountDownLatch(200), first = new CountDownLatch(1);
            for (int i = 0; i < 200; i++) queue.execute(() -> {
                try {
                    first.await();
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
                most.accumulateAndGet(running.incrementAndGet(), Math::max);
                running.decrementAndGet();
                done.countDown();
            });
            assertEquals(2, started.get(), "threads for 200 waiting tasks");
            first.countDown();
            assertTrue(done.await(20, TimeUnit.SECONDS));
            assertTrue(most.get() <= 2);
        } finally {
            threads.shutdownNow();
        }
    }

    @Test void workRunsAtOnceWhenTheServerStops() {
        AtomicInteger ran = new AtomicInteger();
        IoQueue refused = new IoQueue(task -> { throw new IllegalStateException("plugin disabled"); }, 2, logger);
        refused.execute(ran::incrementAndGet);
        assertEquals(1, ran.get(), "the scheduler takes no more work");
        IoQueue closed = new IoQueue(queued::add, 2, logger);
        closed.close();
        closed.execute(ran::incrementAndGet);
        assertEquals(2, ran.get());
        assertTrue(queued.isEmpty());
        IoQueue broken = new IoQueue(Runnable::run, 1, logger);
        broken.execute(() -> { throw new IllegalArgumentException("one bad task"); });
        broken.execute(ran::incrementAndGet);
        assertEquals(3, ran.get());
    }
}
