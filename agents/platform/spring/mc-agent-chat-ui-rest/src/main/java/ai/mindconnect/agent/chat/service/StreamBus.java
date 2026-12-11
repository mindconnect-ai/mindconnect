package ai.mindconnect.agent.chat.service;

import ai.mindconnect.channel.Channel;
import ai.mindconnect.channel.ChannelRegistry;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.common.TestOnly;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-session fan-out to SSE emitters, one per chat session (kept by
 * {@link SessionStreams}). Sequencing, replay buffer and fan-out belong to
 * {@link Channel}; this class is the SSE edge.
 *
 * <p>Channel gives each subscriber a bounded queue drained by its own virtual
 * thread: a slow reader loses history, never the turn, and never anybody
 * else's.
 *
 * <p><b>The replay floor.</b> Patches are APPEND operations against a page
 * rendered from persisted history, so replaying a finished turn would add
 * every message a second time. A turn therefore raises the floor
 * ({@link #startTurn}), and no subscriber is replayed from before it. Clamping
 * rather than clearing: the events stay in the buffer for anything that
 * legitimately asks for them, and nothing has to reach into the channel.
 */
public final class StreamBus {

    /** Replay depth, in events. */
    public static final int BUFFER_SIZE = ChannelRegistry.DEFAULT_BUFFER;

    /**
     * One SSE frame. {@code seq} is the channel's position, filled in on the
     * way out. {@code name} is the SSE event name ({@code "patch"},
     * {@code "error"}, {@code "done"}); {@code data} is the payload.
     */
    public record Event(long seq, String name, String data) { }

    /**
     * What travels on the channel: a frame that does not know its position.
     *
     * @param only the one page it is for; {@code null} for every page
     */
    record Frame(String name, String data, SseEmitter only) { }

    /**
     * Channels are normally handed out by a registry keyed by id. Here the bus
     * IS the identity — {@link SessionStreams} already keeps one per session —
     * so each bus owns a private registry with a single channel rather than
     * inventing a second id space.
     */
    private static final AtomicLong CHANNEL_IDS = new AtomicLong();

    private final ChannelRegistry registry = new ChannelRegistry();
    private final Channel<Frame> channel = registry.channel("chat-ui-" + CHANNEL_IDS.incrementAndGet());
    private final Map<SseEmitter, Subscription> subscriptions = new ConcurrentHashMap<>();

    /**
     * No subscriber is replayed from before this point. Raised at each turn
     * start, so a client attaching with an old cursor still sees only the turn
     * that is running.
     */
    private volatile long replayFloor;

    /** Never blocks on a slow reader. */
    public void publish(String name, String data) {
        channel.publish(new Frame(name, data, null));
    }

    /** For one attached page alone, in order with what is published for every page. */
    public void publishTo(SseEmitter page, String name, String data) {
        channel.publish(new Frame(name, data, page));
    }

    /**
     * Everything published from here on belongs to a new turn; nothing older
     * may be replayed into a page that already renders it.
     */
    public void startTurn() {
        replayFloor = channel.lastSeq();
    }

    /**
     * Replays buffered events after {@code lastSeq}, clamped to the current
     * turn, then follows the live feed. Pass {@link #lastSeq()} to skip replay.
     */
    @TestOnly
    public void attach(SseEmitter emitter, long lastSeq) {
        attach(emitter, lastSeq, List.of());
    }

    /**
     * Attach with a PRELUDE — the frames that bring a client joining mid-turn
     * up to the current state, sent ahead of the replay.
     *
     * <p>The cursor is read <em>before</em> the prelude goes out, so anything
     * published while it is being written is still delivered by the
     * subscription: no gap, and no duplicate either, since the subscription
     * starts from exactly that point.
     */
    public void attach(SseEmitter emitter, long lastSeq, List<Event> prelude) {
        long cursor = Math.max(Math.max(lastSeq, replayFloor), 0);
        cursor = Math.min(cursor, channel.lastSeq());

        for (Event e : prelude) {
            if (!sendTo(emitter, e)) {
                return;                        // emitter already broken
            }
        }

        Subscription subscription = channel.subscribe(cursor,
                event -> {
                    Frame frame = event.value();
                    if (frame.only() == null || frame.only() == emitter) {
                        sendTo(emitter, new Event(event.seq(), frame.name(), frame.data()));
                    }
                });
        Subscription previous = subscriptions.put(emitter, subscription);
        if (previous != null) {
            previous.close();                  // a re-attach of the same emitter
        }
    }

    public void detach(SseEmitter emitter) {
        Subscription subscription = subscriptions.remove(emitter);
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

    /**
     * Sends an SSE comment to every subscriber and drops those that fail. Two
     * jobs in one: it keeps alive a connection a proxy would otherwise cut as
     * idle, and a failed write is how a client that went away is noticed — the
     * channel deliberately does not drop a consumer that throws, so nothing
     * else would tell us.
     *
     * <p>Written straight to the emitters rather than published: a heartbeat
     * is not part of the stream's history and must not take a sequence number
     * or a buffer slot.
     */
    public void ping() {
        for (SseEmitter emitter : subscriptions.keySet()) {
            try {
                emitter.send(SseEmitter.event().comment("hb"));
            } catch (Exception e) {
                detach(emitter);
            }
        }
    }

    /** The shutdown path: clients see a clean stream end rather than an SSE that never closes. */
    public void closeAll() {
        for (Map.Entry<SseEmitter, Subscription> entry : subscriptions.entrySet()) {
            entry.getValue().close();
            try {
                entry.getKey().complete();
            } catch (Exception ignore) {
                // already gone
            }
        }
        subscriptions.clear();
    }

    private static boolean sendTo(SseEmitter emitter, Event event) {
        try {
            emitter.send(SseEmitter.event()
                    .id(Long.toString(event.seq()))
                    .name(event.name())
                    .data(event.data()));
            return true;
        } catch (Exception e) {
            // Emitter closed by the client, or a transport error. The
            // heartbeat reaps it; throwing here would only be logged by the
            // channel and must not take the drain thread down.
            return false;
        }
    }
}
