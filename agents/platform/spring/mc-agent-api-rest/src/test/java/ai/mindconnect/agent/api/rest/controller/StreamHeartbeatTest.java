package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** A stream kept open is written to now and then; one whose client went away is let go at the next beat. */
class StreamHeartbeatTest {

    /** An emitter that counts what is written to it, or fails as a closed connection does. */
    private static final class Connection extends SseEmitter {
        private final boolean gone;
        private final AtomicInteger written = new AtomicInteger();

        Connection(boolean gone) {
            super(0L);
            this.gone = gone;
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (gone) {
                throw new IOException("Broken pipe");
            }
            written.incrementAndGet();
        }
    }

    @Test
    void a_client_that_went_away_is_let_go_and_one_still_there_hears_the_beat() {
        try (StreamHeartbeat heartbeat = new StreamHeartbeat(Duration.ofHours(1))) {
            Connection there = new Connection(false);
            Connection gone = new Connection(true);
            AtomicInteger releasedThere = new AtomicInteger();
            AtomicInteger releasedGone = new AtomicInteger();
            heartbeat.keep(there, releasedThere::incrementAndGet);
            heartbeat.keep(gone, releasedGone::incrementAndGet);

            heartbeat.beat();
            heartbeat.beat();

            assertThat(there.written).hasValue(2);
            assertThat(releasedThere).hasValue(0);
            assertThat(releasedGone).as("once").hasValue(1);
        }
    }

    @Test
    void a_stream_ended_by_the_server_lets_go_once() {
        try (StreamHeartbeat heartbeat = new StreamHeartbeat(Duration.ofHours(1))) {
            Connection there = new Connection(false);
            AtomicInteger released = new AtomicInteger();
            heartbeat.keep(there, released::incrementAndGet);

            heartbeat.end(there);
            heartbeat.beat();

            assertThat(released).hasValue(1);
            assertThat(there.written).as("no beat after the end").hasValue(0);
        }
    }
}
