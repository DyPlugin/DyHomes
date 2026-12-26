package dev.dyhomes.storage;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Runs file work off the server thread on a few workers at most. The server's async scheduler starts one thread per
 * task, so an import that touches thousands of homes files would otherwise start thousands of threads at once.
 */
public final class IoQueue implements Executor {
    private final Executor async;
    private final int workers;
    private final Logger logger;
    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private final AtomicInteger running = new AtomicInteger();
    private volatile boolean closed;

    public IoQueue(Executor async, int workers, Logger logger) {
        this.async = async;
        this.workers = Math.max(1, workers);
        this.logger = logger;
    }

    @Override
    public void execute(Runnable task) {
        if (closed) {
            task.run();
            return;
        }
        tasks.add(task);
        startWorker();
    }

    private void startWorker() {
        int now;
        do {
            now = running.get();
            if (now >= workers) return;
        } while (!running.compareAndSet(now, now + 1));
        try {
            async.execute(this::work);
        } catch (RuntimeException rejected) {
            work(); // The scheduler no longer accepts work (plugin stopping).
        }
    }

    private void work() {
        try {
            Runnable task;
            while ((task = tasks.poll()) != null) {
                try {
                    task.run();
                } catch (RuntimeException failure) {
                    logger.log(Level.WARNING, "A background file task failed", failure);
                }
            }
        } finally {
            running.decrementAndGet();
            if (!tasks.isEmpty()) startWorker();
        }
    }

    /**
     * From now on work runs at once on the calling thread, and work still waiting is dropped. The stores are flushed
     * right after this, which writes everything that was waiting.
     */
    public void close() {
        closed = true;
        tasks.clear();
    }
}
