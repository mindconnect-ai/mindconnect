package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiEventSink;
import io.vertx.core.http.HttpServerResponse;

import java.util.ArrayList;
import java.util.List;

/** Writes events to an open response as server-sent events, from any thread. */
final class VertxUiEventSink implements UiEventSink {

    private final HttpServerResponse response;
    private final List<Runnable> whenClosed = new ArrayList<>();
    private boolean closed;

    VertxUiEventSink(HttpServerResponse response) {
        this.response = response;
    }

    @Override
    public void send(String event, Object data) {
        write(UiEventSink.frame(event, null, data));
    }

    @Override
    public void send(String event, long id, Object data) {
        write(UiEventSink.frame(event, id, data));
    }

    @Override
    public void heartbeat() {
        write(HEARTBEAT_FRAME);
    }

    private void write(String frame) {
        // Written under the lock, so that closing cannot end the response between the check and the write.
        synchronized (this) {
            if (closed) return;
            // The client going away is told by the response's close handler, not by this write.
            response.write(frame);
        }
    }

    @Override
    public void close() {
        List<Runnable> callbacks;
        synchronized (this) {
            if (closed) return;
            closed = true;
            callbacks = List.copyOf(whenClosed);
            whenClosed.clear();
        }
        if (!response.ended() && !response.closed()) response.end();
        callbacks.forEach(Runnable::run);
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
}
