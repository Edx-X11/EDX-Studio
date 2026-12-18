package xyz.etworks.studio.core;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * WatchService-backed monitor for live disk edits by terminal agents.
 *
 * <p>Events are debounced for 250ms by default and dispatched on the calling thread of
 * {@link #pollEvents()} (or on the watcher thread when {@link #start()} is used). No external
 * binaries, sockets, or GPU resources are involved.</p>
 */
public final class ProjectFileWatcher implements Closeable {

    public static final long DEFAULT_DEBOUNCE_MILLIS = 250L;

    public interface ChangeListener {
        void onFilesChanged(Set<Path> changedFiles);
    }

    private final Path root;
    private final long debounceNanos;
    private final LongSupplier clock;
    private final ChangeListener listener;
    private final WatchService watchService;
    private final Map<Path, Long> pending = new LinkedHashMap<>();

    private Thread watcherThread;
    private volatile boolean running;

    public ProjectFileWatcher(Path root, ChangeListener listener) throws IOException {
        this(root, DEFAULT_DEBOUNCE_MILLIS, listener, System::nanoTime);
    }

    public ProjectFileWatcher(Path root, long debounceMillis, ChangeListener listener) throws IOException {
        this(root, debounceMillis, listener, System::nanoTime);
    }

    /** Package-private clock injection keeps debounce tests deterministic. */
    ProjectFileWatcher(Path root, long debounceMillis, ChangeListener listener, LongSupplier clock) throws IOException {
        this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
        this.debounceNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(0L, debounceMillis));
        this.listener = Objects.requireNonNull(listener, "listener");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.watchService = FileSystems.getDefault().newWatchService();
        registerTree(root);
    }

    public Path root() {
        return root;
    }

    /** Starts a daemon polling thread. Calling twice is a no-op. */
    public synchronized void start() {
        if (running) return;
        running = true;
        watcherThread = new Thread(this::watchLoop, "edx-project-file-watcher");
        watcherThread.setDaemon(true);
        watcherThread.start();
    }

    /** Drains available events and dispatches entries whose debounce window elapsed. */
    public int pollEvents() throws IOException {
        WatchKey key;
        int dispatched = 0;
        while ((key = watchService.poll()) != null) {
            for (WatchEvent<?> event : key.pollEvents()) {
                if (event.kind() == StandardWatchEventKinds.OVERFLOW) continue;
                Path relative = (Path) event.context();
                Path changed = ((Path) key.watchable()).resolve(relative).toAbsolutePath().normalize();

                if (Files.isDirectory(changed) && event.kind() == StandardWatchEventKinds.ENTRY_CREATE) {
                    registerTree(changed);
                }
                recordChange(changed);
            }
            if (!key.reset()) {
                // Directory vanished; ignore. The next project reload re-registers the tree.
            }
        }
        dispatched += flushDue(clock.getAsLong());
        return dispatched;
    }

    /** Immediately dispatches all pending changes; useful on shutdown and in tests. */
    public int flushNow() {
        return flushDue(Long.MAX_VALUE);
    }

    /** Package-private seam used by debounce tests; also normalizes real WatchService events. */
    void recordChange(Path changed) {
        Path normalized = changed.toAbsolutePath().normalize();
        if (!normalized.startsWith(root) || !isWatched(normalized)) return;
        synchronized (pending) {
            pending.put(normalized, clock.getAsLong());
        }
    }

    private int flushDue(long now) {
        List<Path> due = new ArrayList<>();
        synchronized (pending) {
            var iterator = pending.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<Path, Long> entry = iterator.next();
                if (now - entry.getValue() >= debounceNanos) {
                    due.add(entry.getKey());
                    iterator.remove();
                }
            }
        }
        if (due.isEmpty()) return 0;
        listener.onFilesChanged(Set.copyOf(due));
        return due.size();
    }

    private void watchLoop() {
        while (running) {
            try {
                pollEvents();
                Thread.sleep(25);
            } catch (ClosedWatchServiceException e) {
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException e) {
                // A broken watch must not take down the studio; polling resumes next tick.
            }
        }
    }

    private void registerTree(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return;
        try (var paths = Files.walk(directory)) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                if (Files.isDirectory(path)) {
                    path.register(watchService,
                            StandardWatchEventKinds.ENTRY_CREATE,
                            StandardWatchEventKinds.ENTRY_MODIFY,
                            StandardWatchEventKinds.ENTRY_DELETE);
                }
            }
        }
    }

    private static boolean isWatched(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.equals("rbitex.json")
                || name.endsWith(".rbis")
                || name.endsWith(".rbinbt")
                || name.endsWith(".png");
    }

    @Override
    public synchronized void close() {
        running = false;
        if (watcherThread != null) watcherThread.interrupt();
        try {
            watchService.close();
        } catch (IOException ignored) {
            // Best effort shutdown.
        }
    }
}
