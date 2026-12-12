package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.ui.endpoint.UiEventSink;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;

/** Chat UI on Spring: a page's {@link SseEmitter} as the sink its chat stream writes to, closed once a write fails. */
final class SseEmitterSink implements UiEventSink {

    private final SseEmitter emitter;
    private final List<Runnable> whenClosed = new ArrayList<>();
    private boolean closed;

    SseEmitterSink(SseEmitter emitter) {
        this.emitter = emitter;
        emitter.onCompletion(this::closed);
        emitter.onError(error -> closed());
        emitter.onTimeout(this::closed);
    }

    @Override
    public void send(String event, Object data) {
        write(SseEmitter.event().name(event).data(UiEventSink.text(data)));
    }

    @Override
    public void send(String event, long id, Object data) {
        write(SseEmitter.event().id(Long.toString(id)).name(event).data(UiEventSink.text(data)));
    }

    @Override
    public void heartbeat() {
        write(SseEmitter.event().comment("hb"));
    }

    @Override
    public void close() {
        synchronized (this) {
            if (closed) return;
        }
        try {
            emitter.complete();
        } finally {
            closed();
        }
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

    private void write(SseEmitter.SseEventBuilder frame) {
        synchronized (this) {
            if (closed) return;
        }
        try {
            emitter.send(frame);
        } catch (Exception clientGone) {
            closed();
        }
    }

    private void closed() {
        List<Runnable> callbacks;
        synchronized (this) {
            if (closed) return;
            closed = true;
            callbacks = List.copyOf(whenClosed);
            whenClosed.clear();
        }
        callbacks.forEach(Runnable::run);
    }
}
