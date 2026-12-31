package zes.grh.compat;

import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pure-Java zero-Coroutines async execution pool with main-thread dispatch,
 * cancellation tokens, and bounded concurrency Semaphore (API 1 native).
 */
public final class AsyncPool {
    public static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newFixedThreadPool(4);

    private AsyncPool() {}

    public interface Producer<T> {
        T run() throws Exception;
    }

    public interface Consumer<T> {
        void accept(T value);
    }

    public static final class Task {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        private volatile Future<?> future;

        void bind(Future<?> f) { this.future = f; }
        public boolean isCancelled() { return cancelled.get(); }
        public void cancel() {
            cancelled.set(true);
            Future<?> f = future;
            if (f != null) f.cancel(true);
        }
    }

    public static Task runIo(final Runnable work) {
        final Task task = new Task();
        task.bind(IO.submit(new Runnable() {
            @Override
            public void run() {
                if (task.isCancelled()) return;
                try { work.run(); } catch (Throwable ignored) {}
            }
        }));
        return task;
    }

    public static <T> Task ioToMain(final Producer<T> bg, final Consumer<T> ui) {
        final Task task = new Task();
        task.bind(IO.submit(new Runnable() {
            @Override
            public void run() {
                if (task.isCancelled()) return;
                T result = null;
                try { result = bg.run(); } catch (Throwable ignored) {}
                if (task.isCancelled()) return;
                final T finalResult = result;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!task.isCancelled() && ui != null) ui.accept(finalResult);
                    }
                });
            }
        }));
        return task;
    }

    public static <T> Task ioToMainLimited(final Semaphore gate, final Producer<T> bg, final Consumer<T> ui) {
        final Task task = new Task();
        task.bind(IO.submit(new Runnable() {
            @Override
            public void run() {
                if (task.isCancelled()) return;
                boolean acquired = false;
                T result = null;
                try {
                    gate.acquire();
                    acquired = true;
                    if (task.isCancelled()) return;
                    result = bg.run();
                } catch (Throwable ignored) {
                } finally {
                    if (acquired) gate.release();
                }
                if (task.isCancelled()) return;
                final T finalResult = result;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!task.isCancelled() && ui != null) ui.accept(finalResult);
                    }
                });
            }
        }));
        return task;
    }

    public static void postMain(Runnable r) {
        MAIN.post(r);
    }

    public static void postMainDelayed(Runnable r, long delayMs) {
        MAIN.postDelayed(r, delayMs);
    }

    public static void removeMain(Runnable r) {
        MAIN.removeCallbacks(r);
    }
}
