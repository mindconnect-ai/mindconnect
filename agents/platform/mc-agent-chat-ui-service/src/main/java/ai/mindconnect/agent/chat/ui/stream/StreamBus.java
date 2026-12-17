package ai.mindconnect.agent.chat.ui.stream;

import ai.mindconnect.channel.Channel;
import ai.mindconnect.channel.ChannelRegistry;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.ui.endpoint.UiEventSink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Chat UI: one chat's stream to the pages attached to it — prelude, then replay from the current turn on, then
 * the live feed — kept per subscriber on a {@link Channel} and dropped once the page's sink is closed.
 */
public final class StreamBus {

    private static final Logger log = LoggerFactory.getLogger(StreamBus.class);

    public static final int BUFFER_SIZE = ChannelRegistry.DEFAULT_BUFFER;

    public record Event(long seq, String name, String data) { }

    record Frame(String name, String data, UiEventSink only) { }

    private static final AtomicLong CHANNEL_IDS = new AtomicLong();

    private final ChannelRegistry registry = new ChannelRegistry();
    private final Channel<Frame> channel = registry.channel("chat-ui-" + CHANNEL_IDS.incrementAndGet());
    private final Map<UiEventSink, Subscription> subscriptions = new ConcurrentHashMap<>();

    private volatile long replayFloor;

    public void publish(String name, String data) {
        channel.publish(new Frame(name, data, null));
    }

    public void publishTo(UiEventSink page, String name, String data) {
        channel.publish(new Frame(name, data, page));
    }

    public void startTurn() {
        replayFloor = channel.lastSeq();
    }

    @TestOnly
    public void attach(UiEventSink sink, long lastSeq) {
        attach(sink, lastSeq, List.of());
    }

    public void attach(UiEventSink sink, long lastSeq, List<Event> prelude) {
        long cursor = Math.max(Math.max(lastSeq, replayFloor), 0);
        cursor = Math.min(cursor, channel.lastSeq());

        AtomicBoolean closed = new AtomicBoolean();
        sink.onClose(() -> {
            closed.set(true);
            detach(sink);
        });
        for (Event e : prelude) {
            if (!sendTo(sink, e) || closed.get()) {
                return;
            }
        }

        Subscription subscription = channel.subscribe(cursor,
                event -> {
                    Frame frame = event.value();
                    if (frame.only() == null || frame.only() == sink) {
                        sendTo(sink, new Event(event.seq(), frame.name(), frame.data()));
                    }
                });
        Subscription previous = subscriptions.put(sink, subscription);
        if (previous != null) {
            previous.close();
        }
        if (closed.get()) {
            detach(sink);
        }
    }

    public void detach(UiEventSink sink) {
        Subscription subscription = subscriptions.remove(sink);
        if (subscription != null) {
            subscription.close();
        }
    }

    public int subscriberCount() {
        return subscriptions.size();
    }

    public long lastSeq() {
        return channel.lastSeq();
    }

    public void ping() {
        for (UiEventSink sink : subscriptions.keySet()) {
            try {
                sink.heartbeat();
            } catch (RuntimeException e) {
                end(sink, e);
            }
        }
    }

    public void closeAll() {
        for (Map.Entry<UiEventSink, Subscription> entry : subscriptions.entrySet()) {
            entry.getValue().close();
            try {
                entry.getKey().close();
            } catch (RuntimeException alreadyGone) {
                continue;
            }
        }
        subscriptions.clear();
    }

    private boolean sendTo(UiEventSink sink, Event event) {
        try {
            sink.send(event.name(), event.seq(), event.data());
            return true;
        } catch (RuntimeException e) {
            end(sink, e);
            return false;
        }
    }

    /** A page the bus failed for: closed, so the browser sees the stream end (a sink that lost its client does not throw). */
    private void end(UiEventSink sink, RuntimeException failure) {
        log.warn("Chat stream ended after a failure: {}", failure.toString(), failure);
        detach(sink);
        try {
            sink.close();
        } catch (RuntimeException alreadyGone) {
            // nothing left to end
        }
    }
}
