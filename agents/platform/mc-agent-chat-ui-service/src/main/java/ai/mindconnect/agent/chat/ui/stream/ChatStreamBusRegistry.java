package ai.mindconnect.agent.chat.ui.stream;

import ai.mindconnect.ui.endpoint.UiEventSink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 * Chat UI: one live {@link StreamBus} per chat session, outliving its turns, with the catch-up of the running
 * turn; a 25 s heartbeat keeps pages alive and drops a bus nobody listens to.
 */
public class ChatStreamBusRegistry implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamBusRegistry.class);

    static final Duration HEARTBEAT = Duration.ofSeconds(25);

    private final Map<String, StreamBus> buses = new ConcurrentHashMap<>();

    private final Set<String> busy = ConcurrentHashMap.newKeySet();

    private final ScheduledExecutorService pulse = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("chat-stream-heartbeat").daemon(true).inheritInheritableThreadLocals(false).factory());

    public ChatStreamBusRegistry() {
        pulse.scheduleWithFixedDelay(this::beat,
                HEARTBEAT.toSeconds(), HEARTBEAT.toSeconds(), TimeUnit.SECONDS);
    }

    private final Map<String, ChatSessionTreeWatcher> watches = new ConcurrentHashMap<>();
    private volatile Function<String, ChatSessionTreeWatcher> watcher = channelId -> null;

    public void watchWith(Function<String, ChatSessionTreeWatcher> watcher) {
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

    public void pageAttached(String channelId, UiEventSink page) {
        watch(channelId).ifPresent(watch -> watch.pageAttached(page));
    }

    public Optional<ChatSessionTreeWatcher> watch(String channelId) {
        return Optional.ofNullable(watches.get(channelId));
    }

    public long lastSeq(String channelId) {
        return find(channelId).map(StreamBus::lastSeq).orElse(0L);
    }

    public Optional<StreamBus> find(String channelId) {
        return Optional.ofNullable(buses.get(channelId));
    }

    public StreamBus turnStarted(String channelId) {
        busy.add(channelId);
        catchUps.remove(channelId);
        StreamBus bus = bus(channelId);
        bus.startTurn();
        return bus;
    }

    public void turnEnded(String channelId) {
        busy.remove(channelId);
        catchUps.remove(channelId);
    }

    public record CatchUp(SequencedMap<String, String> cards, String bubblePatch, String textPatch) {

        private static final CatchUp EMPTY = new CatchUp(new LinkedHashMap<>(), null, null);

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

    public void rememberBubble(String channelId, String patchJson) {
        catchUps.merge(channelId, new CatchUp(new LinkedHashMap<>(), patchJson, null),
                (c, n) -> new CatchUp(c.cards(), patchJson, null));
    }

    public void rememberText(String channelId, String patchJson) {
        catchUps.computeIfPresent(channelId, (k, c) -> new CatchUp(c.cards(), c.bubblePatch(), patchJson));
    }

    public void rememberCard(String channelId, String nodeId, String patchJson) {
        if (patchJson == null) return;
        catchUps.compute(channelId, (k, c) ->
                (c == null ? CatchUp.EMPTY : c).withCards(cards -> cards.put(nodeId, patchJson)));
    }

    public void forgetCard(String channelId, String nodeId) {
        catchUps.computeIfPresent(channelId, (k, c) -> c.withCards(cards -> cards.remove(nodeId)));
    }

    public void forgetCardsStartingWith(String channelId, String prefix) {
        catchUps.computeIfPresent(channelId, (k, c) -> c.withCards(cards -> cards.keySet().removeIf(id -> id.startsWith(prefix))));
    }

    public Optional<CatchUp> catchUp(String channelId) {
        return Optional.ofNullable(catchUps.get(channelId));
    }

    private void beat() {
        for (var entry : buses.entrySet()) {
            String channelId = entry.getKey();
            StreamBus bus = entry.getValue();
            try {
                bus.ping();
            } catch (RuntimeException e) {
                log.warn("Heartbeat failed for {}: {}", channelId, e.toString(), e);
            }
            if (bus.subscriberCount() == 0 && !busy.contains(channelId) && buses.remove(channelId, bus)) {
                closeWatch(channelId);
                log.debug("Closed idle session stream {}", channelId);
            }
        }
    }

    private void closeWatch(String channelId) {
        ChatSessionTreeWatcher watch = watches.remove(channelId);
        if (watch == null) return;
        try {
            watch.close();
        } catch (RuntimeException e) {
            log.warn("Closing the watch of {} failed: {}", channelId, e.toString(), e);
        }
    }

    @Override
    public void close() {
        pulse.shutdownNow();
        buses.values().forEach(StreamBus::closeAll);
        buses.clear();
        watches.keySet().forEach(this::closeWatch);
    }
}
