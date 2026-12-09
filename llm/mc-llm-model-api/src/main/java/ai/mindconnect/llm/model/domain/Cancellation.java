package ai.mindconnect.llm.model.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * A cancel flag plus abort hooks: a chat model registers one that closes its HTTP
 * call, so a cancel stops generation, and billing, at once. Single use; unregister a
 * hook whose operation ended, so the hooks stay bounded.
 */
public final class Cancellation {

    private volatile boolean cancelled = false;
    private final List<Runnable> abortHooks = new ArrayList<>();

    /** A hook registered after the cancel runs immediately. */
    public synchronized Registration registerAbort(Runnable abortHook) {
        if (cancelled) {
            try { abortHook.run(); } catch (Exception ignored) {}
            return () -> {};
        }
        abortHooks.add(abortHook);
        return () -> {
            synchronized (Cancellation.this) {
                abortHooks.remove(abortHook);
            }
        };
    }

    /** Idempotent. Sets the flag and runs every registered abort hook. */
    public synchronized void cancel() {
        if (cancelled) return;
        cancelled = true;
        for (Runnable hook : abortHooks) {
            try { hook.run(); } catch (Exception ignored) {}
        }
        abortHooks.clear();
    }

    public boolean isCancelled() { return cancelled; }

    /** A fresh handle, for a caller that never cancels. */
    public static Cancellation none() { return new Cancellation(); }

    /** Revokes a hook once its operation ended. */
    @FunctionalInterface
    public interface Registration { void unregister(); }
}
