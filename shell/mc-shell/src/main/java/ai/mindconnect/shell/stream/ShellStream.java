package ai.mindconnect.shell.stream;

import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.contribution.StreamSink;
import ai.mindconnect.shell.contribution.StreamSource;
import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.ui.model.UiPatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The one live stream per browser tab: every module's source is attached to a page when it opens and detached when
 * it closes, so the number of connections a browser holds does not grow with the number of modules.
 */
public final class ShellStream implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ShellStream.class);

    public static final String CHANNEL_ID = "shell-stream";
    public static final String STREAM_URL = "/shell/stream";

    private static final long HEARTBEAT_SECONDS = 20;

    private final List<StreamSource> sources;
    private final Map<UiEventSink, List<StreamSource.Attachment>> attached = new ConcurrentHashMap<>();
    private final ScheduledExecutorService pulse = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("shell-stream-heartbeat").daemon(true).factory());

    public ShellStream(List<StreamSource> sources) {
        this.sources = List.copyOf(sources);
        pulse.scheduleWithFixedDelay(this::heartbeat, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
    }

    public void attach(UiEventSink page, ShellViewer viewer) {
        page.heartbeat();
        StreamSink sink = new PageSink(page);
        attached.put(page, sources.stream().map(source -> source.attach(viewer, sink)).toList());
        page.onClose(() -> detach(page));
    }

    public int openPages() {
        return attached.size();
    }

    @Override
    public void close() {
        pulse.shutdownNow();
        for (UiEventSink page : List.copyOf(attached.keySet())) {
            detach(page);
            page.close();
        }
    }

    private void detach(UiEventSink page) {
        List<StreamSource.Attachment> attachments = attached.remove(page);
        if (attachments != null) attachments.forEach(StreamSource.Attachment::detach);
    }

    private void heartbeat() {
        for (UiEventSink page : attached.keySet()) {
            try {
                page.heartbeat();
            } catch (RuntimeException e) {
                end(page, e);
            }
        }
    }

    /** A page the stream failed for is closed, so the browser sees the stream end and reconnects. */
    private void end(UiEventSink page, RuntimeException failure) {
        log.warn("Shell stream ended after a failure: {}", failure.toString(), failure);
        detach(page);
        page.close();
    }

    private final class PageSink implements StreamSink {

        private final UiEventSink page;

        private PageSink(UiEventSink page) {
            this.page = page;
        }

        @Override
        public void patch(UiPatch patch) {
            event(UiEventSink.PATCH_EVENT, patch);
        }

        @Override
        public void event(String name, Object data) {
            try {
                page.send(name, data);
            } catch (RuntimeException e) {
                end(page, e);
            }
        }
    }
}
