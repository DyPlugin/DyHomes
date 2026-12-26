package dev.dyhomes.storage;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Writes a small YAML file off the server thread. The caller hands over a snapshot of the data; turning it into text
 * and writing it both happen in the background. Quick changes in a row are merged into one write of the newest
 * snapshot, and an older one is never written after a newer one. A null text deletes the file.
 * <p>
 * A snapshot stays here until it is on disk. When a write fails (disk full, file locked by a backup) nothing is lost:
 * {@link #retry()}, the next change and {@link #flush()} try again, and {@link #read()} uses the snapshot meanwhile.
 */
public final class DeferredWriter {
    private record Snapshot(long sequence, Supplier<String> content) {
    }

    private final File file;
    private final Logger logger;
    private final Executor executor;
    private final AtomicReference<Snapshot> pending = new AtomicReference<>();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    private final AtomicLong sequence = new AtomicLong();
    private long written;
    private volatile boolean failing;

    public DeferredWriter(File file, Logger logger, Executor executor) {
        this.file = file;
        this.logger = logger;
        this.executor = executor == null ? Runnable::run : executor;
    }

    /**
     * Queues the newest state of the file; a null text deletes it. {@code content} runs later on another thread, so it
     * must only read data that no longer changes, or lock it.
     */
    public void submit(Supplier<String> content) {
        pending.set(new Snapshot(sequence.incrementAndGet(), content));
        schedule();
    }

    private void schedule() {
        if (!scheduled.compareAndSet(false, true)) return;
        try {
            executor.execute(this::drain);
        } catch (RuntimeException rejected) {
            // The scheduler no longer accepts work (plugin stopping); write here instead.
            drain();
        }
    }

    private void drain() {
        boolean saved = true;
        try {
            Snapshot snapshot;
            while (saved && (snapshot = pending.get()) != null) saved = write(snapshot, true);
        } finally {
            scheduled.set(false);
            if (saved && pending.get() != null) schedule();
        }
    }

    /**
     * Writes the newest waiting snapshot now, on the calling thread, so the file on disk is up to date when this
     * returns true. False when it could not be written; the snapshot is kept and tried again later.
     */
    public boolean flush() {
        Snapshot snapshot = pending.get();
        boolean saved = snapshot == null || write(snapshot, false);
        scheduled.set(false); // A background task that was dropped at shutdown must not block later changes.
        return saved;
    }

    /** Tries a failed write again in the background; does nothing when the last write worked. */
    public void retry() {
        if (failing) schedule();
    }

    /**
     * The current content of the file. A waiting change is written first; when that fails (full disk, locked file) the
     * change itself is returned. An unreadable file throws.
     */
    public YamlConfiguration read() throws Exception {
        Snapshot snapshot = flush() ? null : pending.get();
        if (snapshot == null) return YamlFiles.load(file); // Nothing is waiting: another thread may have written it since.
        YamlConfiguration data = new YamlConfiguration();
        String text = snapshot.content().get();
        if (text != null) data.loadFromString(text);
        return data;
    }

    private boolean write(Snapshot snapshot, boolean background) {
        String text = snapshot.content().get(); // Outside the lock: it may lock the data it reads.
        synchronized (this) {
            if (snapshot.sequence() > written) {
                try {
                    if (text == null) java.nio.file.Files.deleteIfExists(file.toPath());
                    else YamlFiles.write(text, file, background);
                    written = snapshot.sequence();
                    if (failing) logger.info(file.getName() + " is saved again.");
                    failing = false;
                } catch (IOException exception) {
                    if (!failing) logger.warning("Could not save " + file.getName() + "; the change is kept in memory and tried again every minute: "
                            + exception);
                    failing = true;
                    return false;
                }
            }
        }
        pending.compareAndSet(snapshot, null);
        return true;
    }
}
