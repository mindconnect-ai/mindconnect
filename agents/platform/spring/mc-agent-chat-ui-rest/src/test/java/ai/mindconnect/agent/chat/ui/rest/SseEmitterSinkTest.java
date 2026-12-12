package ai.mindconnect.agent.chat.ui.rest;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Chat UI on Spring: a page's sink writes the frames the chat's SSE always had and lets go of a page that is gone. */
class SseEmitterSinkTest {

    private static final class WireEmitter extends SseEmitter {
        final List<String> wire = new CopyOnWriteArrayList<>();
        volatile boolean gone;

        WireEmitter() {
            super(0L);
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (gone) throw new IOException("socket closed");
            StringBuilder frame = new StringBuilder();
            for (var part : builder.build()) {
                frame.append(part.getData());
            }
            wire.add(frame.toString());
        }
    }

    @Test
    void an_event_goes_out_with_its_id_name_and_data() {
        var emitter = new WireEmitter();
        var sink = new SseEmitterSink(emitter);

        sink.send("patch", 7, "{\"op\":\"APPEND\"}");

        assertThat(emitter.wire).containsExactly("id:7\nevent:patch\ndata:{\"op\":\"APPEND\"}\n\n");
    }

    @Test
    void the_heartbeat_is_the_hb_comment() {
        var emitter = new WireEmitter();
        var sink = new SseEmitterSink(emitter);

        sink.heartbeat();

        assertThat(emitter.wire).containsExactly(":hb\n\n");
    }

    @Test
    void a_failed_write_closes_the_sink_once_and_silences_it() {
        var emitter = new WireEmitter();
        var sink = new SseEmitterSink(emitter);
        var closings = new AtomicInteger();
        sink.onClose(closings::incrementAndGet);

        emitter.gone = true;
        sink.heartbeat();
        emitter.gone = false;
        sink.send("patch", 8, "later");
        sink.heartbeat();

        assertThat(closings.get()).isEqualTo(1);
        assertThat(emitter.wire).isEmpty();
    }

    @Test
    void a_callback_added_after_closing_runs_at_once() {
        var sink = new SseEmitterSink(new WireEmitter());
        sink.close();
        var closings = new AtomicInteger();

        sink.onClose(closings::incrementAndGet);

        assertThat(closings.get()).isEqualTo(1);
    }
}
