package ai.mindconnect.agent.api.rest.controller;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Keeps the streams open that have no time limit — a session's, a user's, a turn's that may take long: a comment written
 * to each now and then keeps a proxy from closing a quiet connection, and a client that went away
 * is noticed by the write that fails, which lets go of what its stream holds.
 */
final class StreamHeartbeat implements AutoCloseable {

    /** Comfortably inside the 30–60 s idle limit of a typical proxy. */
    static final Duration EVERY = Duration.ofSeconds(25);

    private final Map<SseEmitter, Runnable> open = new ConcurrentHashMap<>();
    private final ScheduledExecutorService pulse = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "rest-stream-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    StreamHeartbeat(Duration every) {
        pulse.scheduleWithFixedDelay(this::beat, every.toMillis(), every.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Keeps {@code emitter} beating until it ends, however it ends; then {@code release} runs, once.
     * The emitter's callbacks are this heartbeat's from now on.
     */
    void keep(SseEmitter emitter, Runnable release) {
        open.put(emitter, release);
        emitter.onCompletion(() -> drop(emitter));
        emitter.onTimeout(() -> drop(emitter));
        emitter.onError(error -> drop(emitter));
    }

    /** Closes the stream from the server's side, as when what it streams is gone. */
    void end(SseEmitter emitter) {
        emitter.complete();
        drop(emitter);
    }

    void beat() {
        for (SseEmitter emitter : open.keySet()) {
            try {
                emitter.send(SseEmitter.event().comment(""));
            } catch (Exception e) {
                emitter.completeWithError(e);
                drop(emitter);
            }
        }
    }

    private void drop(SseEmitter emitter) {
        Runnable release = open.remove(emitter);
        if (release != null) {
            release.run();
        }
    }

    @Override
    public void close() {
        pulse.shutdownNow();
    }
}
