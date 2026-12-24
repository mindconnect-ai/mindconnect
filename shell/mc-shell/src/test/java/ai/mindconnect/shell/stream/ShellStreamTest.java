package ai.mindconnect.shell.stream;

import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.contribution.StreamSink;
import ai.mindconnect.shell.contribution.StreamSource;
import ai.mindconnect.ui.endpoint.UiEventSink;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ShellStreamTest {

    private static final ShellViewer VIEWER = new ShellViewer("ada", "Ada");

    /** A source that remembers the pages attached to it, so a test can send to them. */
    private static final class RecordingSource implements StreamSource {

        private final List<StreamSink> pages = new ArrayList<>();

        @Override
        public Attachment attach(ShellViewer viewer, StreamSink page) {
            pages.add(page);
            return () -> pages.remove(page);
        }
    }

    /** A page that records what it is sent and can be closed as a browser tab is. */
    private static final class RecordingPage implements UiEventSink {

        private final List<String> events = new ArrayList<>();
        private Runnable whenClosed = () -> { };

        @Override
        public void send(String event, Object data) {
            events.add(event + " " + data);
        }

        @Override
        public void send(String event, long id, Object data) {
            send(event, data);
        }

        @Override
        public void heartbeat() {
        }

        @Override
        public void close() {
            whenClosed.run();
        }

        @Override
        public void onClose(Runnable whenClosed) {
            this.whenClosed = whenClosed;
        }
    }

    @Test
    void whatASourceSendsReachesTheOpenPage() {
        RecordingSource source = new RecordingSource();
        RecordingPage page = new RecordingPage();
        try (ShellStream stream = new ShellStream(List.of(source))) {
            stream.attach(page, VIEWER);

            source.pages.get(0).event("issue", "created");

            assertThat(page.events).containsExactly("issue created");
        }
    }

    @Test
    void aClosedPageIsDetachedFromEverySource() {
        RecordingSource first = new RecordingSource();
        RecordingSource second = new RecordingSource();
        RecordingPage page = new RecordingPage();
        try (ShellStream stream = new ShellStream(List.of(first, second))) {
            stream.attach(page, VIEWER);
            assertThat(stream.openPages()).isEqualTo(1);

            page.close();

            assertThat(stream.openPages()).isZero();
            assertThat(first.pages).isEmpty();
            assertThat(second.pages).isEmpty();
        }
    }
}
