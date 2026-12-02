package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.session.domain.TurnId;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One live {@link StreamBus} per chat session, outliving the turns that
 * publish into it: clients attach when they open the session, before anything
 * runs, so a second client can learn that a turn began at all.
 *
 * <p><b>Only the current turn is replayed.</b> A finished turn's patches are
 * APPENDs against a page that already contains them, so replaying them would
 * show the messages twice.
 *
 * <p>The heartbeat is also the liveness check: a failed write drops that
 * subscriber, and a bus with no subscribers and no turn running is discarded.
 */
@Component
public class SessionStreams {

    private static final Logger log = LoggerFactory.getLogger(SessionStreams.class);

    /** Comfortably inside the 30-60s idle timeout of a typical proxy. */
    static final Duration HEARTBEAT = Duration.ofSeconds(25);

    private final Map<String, StreamBus> buses = new ConcurrentHashMap<>();

    /**
     * Channels with a turn currently publishing. A bus must not be evicted
     * while a turn holds a reference to it — the producer captured the
     * object, so dropping it from the map would send later joiners to a
     * different bus and they would see nothing.
     */
    private final Set<String> busy = ConcurrentHashMap.newKeySet();

    private final ScheduledExecutorService pulse = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "chat-stream-heartbeat");
        t.setDaemon(true);
        return t;
    });

    public SessionStreams() {
        pulse.scheduleWithFixedDelay(this::beat,
                HEARTBEAT.toSeconds(), HEARTBEAT.toSeconds(), TimeUnit.SECONDS);
    }

    /**
     * What hears a session between the turns its page started: one per bus, opened with it in the
     * caller's scope and closed when the bus is discarded. None until {@link #watchWith}.
     */
    private final Map<String, TurnWatch> watches = new ConcurrentHashMap<>();
    private volatile Function<String, TurnWatch> watcher = channelId -> null;

    /** The turn of each channel a request of the chat followed last, see {@link #ownTurn}. */
    private final Map<String, TurnId> ownTurns = new ConcurrentHashMap<>();

    /** Opens the watch of each bus from now on; {@code watcher} answers null for a channel it does not watch. */
    public void watchWith(Function<String, TurnWatch> watcher) {
        this.watcher = watcher;
    }

    public StreamBus bus(String channelId) {
        StreamBus bus = buses.computeIfAbsent(channelId, key -> {
            log.debug("Opening session stream {}", key);
            return new StreamBus();
        });
        watches.computeIfAbsent(channelId, watcher);
        return bus;
    }

    /**
     * A request of the chat follows {@code turn} itself: a watch that hears the turn late, after that
     * request let it go, must not draw it a second time.
     */
    public void ownTurn(String channelId, TurnId turn) {
        ownTurns.put(channelId, turn);
    }

    public boolean isOwnTurn(String channelId, TurnId turn) {
        return turn.equals(ownTurns.get(channelId));
    }

    /**
     * A page attached to the channel: a turn the server started before anybody listened is drawn
     * from now on, as a reload in the middle of the chat's own turn sees it.
     */
    public void pageAttached(String channelId) {
        TurnWatch watch = watches.get(channelId);
        if (watch != null) watch.pageAttached();
    }

    public Optional<StreamBus> find(String channelId) {
        return Optional.ofNullable(buses.get(channelId));
    }

    /** Pins the bus against eviction and raises its replay floor to here. */
    public StreamBus turnStarted(String channelId) {
        busy.add(channelId);
        catchUps.remove(channelId);
        StreamBus bus = bus(channelId);
        bus.startTurn();
        return bus;
    }

    /** The turn is over. The bus stays; its subscribers keep listening. */
    public void turnEnded(String channelId) {
        busy.remove(channelId);
        catchUps.remove(channelId);
    }

    /**
     * The patches that bring a late joiner's DOM to the running turn: live
     * cards, the bubble patch, the last token patch. Token patches carry the
     * cumulative text, but a REPLACE lands nowhere without the APPEND that
     * made its target. Rendered JSON, so this layer needs no renderer.
     */
    public record CatchUp(SequencedMap<String, String> cards, String bubblePatch, String textPatch) {

        private static final CatchUp EMPTY = new CatchUp(new LinkedHashMap<>(), null, null);

        /** The card APPENDs, in the order the cards came. */
        public List<String> cardPatches() {
            return List.copyOf(cards.values());
        }

        private CatchUp withCards(Consumer<SequencedMap<String, String>> change) {
            var copy = new LinkedHashMap<>(cards);
            change.accept(copy);
            return new CatchUp(copy, bubblePatch, textPatch);
        }
    }

    private final Map<String, CatchUp> catchUps = new ConcurrentHashMap<>();

    /**
     * The patch that shows the assistant's side: the typing bubble at the
     * start of a turn, replaced by the first token's patch — the one that
     * swaps it for the reply bubble. Either way the text so far is dropped.
     */
    public void rememberBubble(String channelId, String patchJson) {
        catchUps.merge(channelId, new CatchUp(new LinkedHashMap<>(), patchJson, null),
                (c, n) -> new CatchUp(c.cards(), patchJson, null));
    }

    /** The newest token patch; replaces the previous one. */
    public void rememberText(String channelId, String patchJson) {
        catchUps.computeIfPresent(channelId, (k, c) -> new CatchUp(c.cards(), c.bubblePatch(), patchJson));
    }

    /**
     * The APPEND that recreates a live card as it is right now, keyed by its
     * node id: a later call for the same card replaces the earlier one and
     * keeps its place, so a joiner sees the cards in the order they came.
     */
    public void rememberCard(String channelId, String nodeId, String patchJson) {
        if (patchJson == null) return;
        catchUps.compute(channelId, (k, c) ->
                (c == null ? CatchUp.EMPTY : c).withCards(cards -> cards.put(nodeId, patchJson)));
    }

    /** The card is on the persisted record now (or gone) — a joiner must not get it twice. */
    public void forgetCard(String channelId, String nodeId) {
        catchUps.computeIfPresent(channelId, (k, c) -> c.withCards(cards -> cards.remove(nodeId)));
    }

    /** Every remembered card whose node id starts with {@code prefix} — they all reached the record at once. */
    public void forgetCardsStartingWith(String channelId, String prefix) {
        catchUps.computeIfPresent(channelId, (k, c) -> c.withCards(cards -> cards.keySet().removeIf(id -> id.startsWith(prefix))));
    }

    /** What a client joining right now needs before the live feed. */
    public Optional<CatchUp> catchUp(String channelId) {
        return Optional.ofNullable(catchUps.get(channelId));
    }

    /** One broken bus must not stop the sweep. */
    private void beat() {
        for (var entry : buses.entrySet()) {
            String channelId = entry.getKey();
            StreamBus bus = entry.getValue();
            try {
                bus.ping();
            } catch (RuntimeException e) {
                log.warn("Heartbeat failed for {}: {}", channelId, e.toString());
            }
            if (bus.subscriberCount() == 0 && !busy.contains(channelId) && buses.remove(channelId, bus)) {
                closeWatch(channelId);
                ownTurns.remove(channelId);
                log.debug("Closed idle session stream {}", channelId);
            }
        }
    }

    private void closeWatch(String channelId) {
        TurnWatch watch = watches.remove(channelId);
        if (watch == null) return;
        try {
            watch.close();
        } catch (RuntimeException e) {
            log.warn("Closing the watch of {} failed: {}", channelId, e.toString());
        }
    }

    @PreDestroy
    void shutdown() {
        pulse.shutdownNow();
        buses.values().forEach(StreamBus::closeAll);
        buses.clear();
        watches.keySet().forEach(this::closeWatch);
    }
}
