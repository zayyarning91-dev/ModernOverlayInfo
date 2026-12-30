package com.modern.overlayinfo;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bounded executors for ALL background work (Phase 3 / audit
 * findings 5, 14, 30). No raw `new Thread` anywhere in the app:
 *
 *  - ROOT_SHELL: 1 thread. Root (su) checks/fetches and Shizuku
 *    transact fetches are serialized, so concurrent su processes
 *    and overlapping precise fetches cannot happen. Queue is
 *    bounded; callers coalesce via Precise's generation/queue
 *    state before submitting, so rejection should not occur in
 *    practice and is reported to the caller when it does.
 *  - WATCHDOG: 1 scheduled thread for su/sh process timeouts.
 *    Separate from ROOT_SHELL because a watchdog must fire while
 *    the root/shell thread is blocked reading process output.
 *  - LYRICS: 2 threads, bounded queue. Rapid song skipping can no
 *    longer spawn unbounded fetch chains; excess work is rejected
 *    and the caller clears its in-flight state / reports busy.
 *  - DISK: 1 thread, serialized DebugLog flushes (writes can never
 *    interleave or race each other).
 *  - IO: 2 threads for misc off-main work (Phase 5): settings
 *    import/export file IO + validation, CPU/StatFs sampling,
 *    UsageStats/PackageManager lookups. Callers coalesce with
 *    single-flight flags / caches, so the bounded queue is ample.
 *
 * Threads are daemon, named, and core threads time out after 30s
 * idle so an idle app holds no permanent worker threads.
 * Pure java.util.concurrent: JVM-testable.
 */
final class Exec {
    private Exec() {}

    static final int ROOT_SHELL_QUEUE = 8;
    static final int LYRICS_THREADS = 2;
    static final int LYRICS_QUEUE = 8;
    static final int DISK_QUEUE = 16;
    static final int IO_THREADS = 2;
    static final int IO_QUEUE = 8;
    static final int NETWORK_QUEUE = 4;

    private static ThreadFactory factory(final String name) {
        final AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, name + "-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    private static ThreadPoolExecutor pool(int threads, int queue,
                                           String name) {
        ThreadPoolExecutor e = new ThreadPoolExecutor(
                threads, threads, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queue), factory(name),
                new ThreadPoolExecutor.AbortPolicy());
        e.allowCoreThreadTimeOut(true);
        return e;
    }

    private static final ThreadPoolExecutor ROOT_SHELL =
            pool(1, ROOT_SHELL_QUEUE, "moi-root-shell");
    private static final ThreadPoolExecutor LYRICS =
            pool(LYRICS_THREADS, LYRICS_QUEUE, "moi-lyrics");
    private static final ThreadPoolExecutor DISK =
            pool(1, DISK_QUEUE, "moi-disk");
    private static final ThreadPoolExecutor IO =
            pool(IO_THREADS, IO_QUEUE, "moi-io");
    // Broadcast HTTP only: a slow news fetch chain can never
    // starve IO (CPU/storage/Shizuku/usage) work.
    private static final ThreadPoolExecutor NETWORK =
            pool(1, NETWORK_QUEUE, "moi-network");
    private static final ScheduledThreadPoolExecutor WATCHDOG =
            new ScheduledThreadPoolExecutor(1, factory("moi-watchdog"));
    static {
        WATCHDOG.setRemoveOnCancelPolicy(true);
        WATCHDOG.allowCoreThreadTimeOut(true);
    }

    /** Submit, returning false instead of throwing when the bounded
     *  queue is full, so callers can clear in-flight state. */
    private static boolean submit(ExecutorService e, Runnable r) {
        if (r == null) return false;
        try { e.execute(r); return true; }
        catch (RejectedExecutionException rejected) { return false; }
    }

    /** Serialized root/shell work (su, Shizuku transact, root
     *  request/auto-check). */
    static boolean rootShell(Runnable r) { return submit(ROOT_SHELL, r); }

    /** Bounded lyrics work (auto fetch, manual, apply, cycle, test). */
    static boolean lyrics(Runnable r) { return submit(LYRICS, r); }

    /** Serialized disk work (DebugLog flush). */
    static boolean disk(Runnable r) { return submit(DISK, r); }

    /** Misc off-main IO (import/export, CPU/StatFs, usage/package). */
    static boolean io(Runnable r) { return submit(IO, r); }

    /** Serialized Broadcast HTTP fetches (weather/news/holidays). */
    static boolean network(Runnable r) { return submit(NETWORK, r); }

    /** One-shot process watchdog. Cancel the future when the
     *  process finishes normally. */
    static ScheduledFuture<?> watchdog(Runnable r, long delayMs) {
        return WATCHDOG.schedule(r, Math.max(0, delayMs),
                TimeUnit.MILLISECONDS);
    }

    // Test/inspection hooks.
    static int rootShellQueueSize() { return ROOT_SHELL.getQueue().size(); }
    static int lyricsQueueSize() { return LYRICS.getQueue().size(); }
    static int diskQueueSize() { return DISK.getQueue().size(); }
    static int lyricsPoolSize() { return LYRICS.getMaximumPoolSize(); }
    static int rootShellPoolSize() {
        return ROOT_SHELL.getMaximumPoolSize();
    }
    static int diskPoolSize() { return DISK.getMaximumPoolSize(); }
    static int ioPoolSize() { return IO.getMaximumPoolSize(); }
    static int ioQueueSize() { return IO.getQueue().size(); }
    static int networkPoolSize() { return NETWORK.getMaximumPoolSize(); }
    static int networkQueueSize() { return NETWORK.getQueue().size(); }
}
