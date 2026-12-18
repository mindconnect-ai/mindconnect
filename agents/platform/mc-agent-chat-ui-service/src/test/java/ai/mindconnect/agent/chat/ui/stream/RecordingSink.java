package ai.mindconnect.agent.chat.ui.stream;

import ai.mindconnect.ui.endpoint.UiEventSink;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** Chat UI tests: a page's sink that keeps each event as "name|data", may stall on each, and may go away. */
public class RecordingSink implements UiEventSink {

    public final List<String> received = new CopyOnWriteArrayList<>();
    public final List<Long> ids = new CopyOnWriteArrayList<>();
    public final AtomicInteger heartbeats = new AtomicInteger();
    private final long delayMs;
    private final List<Runnable> whenClosed = new ArrayList<>();
    private boolean closed;

    public RecordingSink() {
        this(0);
    }

    public RecordingSink(long delayMs) {
        this.delayMs = delayMs;
    }

    @Override
    public void send(String event, Object data) {
        record(event, null, data);
    }

    @Override
    public void send(String event, long id, Object data) {
        record(event, id, data);
    }

    @Override
    public void heartbeat() {
        if (isClosed()) return;
        heartbeats.incrementAndGet();
    }

    @Override
    public void close() {
        goAway();
    }

    @Override
    public void onClose(Runnable callback) {
        synchronized (this) {
            if (!closed) {
                whenClosed.add(callback);
                return;
            }
        }
        callback.run();
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    public void goAway() {
        List<Runnable> callbacks;
        synchronized (this) {
            if (closed) return;
            closed = true;
            callbacks = List.copyOf(whenClosed);
        }
        callbacks.forEach(Runnable::run);
    }

    private void record(String event, Long id, Object data) {
        if (isClosed()) return;
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                goAway();
                return;
            }
        }
        if (id != null) ids.add(id);
        received.add(event + "|" + UiEventSink.text(data));
    }
}
