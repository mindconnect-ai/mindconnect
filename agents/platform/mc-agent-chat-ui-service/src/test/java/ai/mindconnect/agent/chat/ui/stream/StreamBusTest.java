package ai.mindconnect.agent.chat.ui.stream;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The two promises this bus makes to a session with more than one client
 * watching it: one slow reader must not hold up the others, and a finished
 * turn must never be replayed into a page that already renders it.
 */
class StreamBusTest {

    private static void eventually(java.util.function.BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 100 && !condition.getAsBoolean(); i++) {
            Thread.sleep(20);
        }
    }

    @Test
    void aSlowReaderDoesNotHoldUpThePublisher() {
        StreamBus bus = new StreamBus();
        var slow = new RecordingSink(200);
        bus.attach(slow, 0);

        long start = System.nanoTime();
        for (int i = 0; i < 20; i++) {
            bus.publish("patch", "{\"n\":" + i + "}");
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(elapsedMs).isLessThan(1_000);
    }

    @Test
    void everyAttachedClientGetsTheEvent() throws Exception {
        StreamBus bus = new StreamBus();
        var first = new RecordingSink();
        var second = new RecordingSink();
        bus.attach(first, 0);
        bus.attach(second, 0);

        bus.publish("patch", "hello");

        eventually(() -> !first.received.isEmpty() && !second.received.isEmpty());
        assertThat(first.received).hasSize(1);
        assertThat(second.received).hasSize(1);
        assertThat(bus.subscriberCount()).isEqualTo(2);
    }

    @Test
    void aFinishedTurnIsNotReplayedIntoANewClient() throws Exception {
        StreamBus bus = new StreamBus();
        bus.startTurn();
        bus.publish("patch", "turn-1-a");
        bus.publish("patch", "turn-1-b");
        bus.publish("done", "");

        bus.startTurn();
        bus.publish("patch", "turn-2-a");

        var joiner = new RecordingSink();
        bus.attach(joiner, 0);

        eventually(() -> !joiner.received.isEmpty());
        assertThat(joiner.received).hasSize(1);
        assertThat(joiner.received.get(0)).contains("turn-2-a");
    }

    @Test
    void aReconnectReplaysTheRestOfItsOwnTurn() throws Exception {
        StreamBus bus = new StreamBus();
        bus.startTurn();
        bus.publish("patch", "a");
        long seen = bus.lastSeq();
        bus.publish("patch", "b");
        bus.publish("patch", "c");

        var back = new RecordingSink();
        bus.attach(back, seen);

        eventually(() -> back.received.size() >= 2);
        assertThat(back.received).hasSize(2);
        assertThat(back.received.get(0)).contains("b");
        assertThat(back.received.get(1)).contains("c");
    }

    @Test
    void thePreludeArrivesBeforeTheLiveFeed() throws Exception {
        StreamBus bus = new StreamBus();
        bus.startTurn();
        bus.publish("patch", "already-there");

        var joiner = new RecordingSink();
        bus.attach(joiner, bus.lastSeq(),
                List.of(new StreamBus.Event(0, "patch", "catch-up")));
        bus.publish("patch", "live");

        eventually(() -> joiner.received.size() >= 2);
        assertThat(joiner.received).hasSize(2);
        assertThat(joiner.received.get(0)).contains("catch-up");
        assertThat(joiner.received.get(1)).contains("live");
    }

    @Test
    void detachingStopsDelivery() throws Exception {
        StreamBus bus = new StreamBus();
        var sink = new RecordingSink();
        bus.attach(sink, 0);
        bus.publish("patch", "before");
        eventually(() -> !sink.received.isEmpty());

        bus.detach(sink);
        bus.publish("patch", "after");
        Thread.sleep(100);

        assertThat(bus.subscriberCount()).isZero();
        assertThat(sink.received).hasSize(1);
        assertThat(sink.received.get(0)).contains("before");
    }

    @Test
    void theHeartbeatDropsAClientThatIsGone() {
        StreamBus bus = new StreamBus();
        var dead = new RecordingSink() {
            @Override
            public void heartbeat() {
                goAway();
            }
        };
        bus.attach(dead, 0);
        assertThat(bus.subscriberCount()).isEqualTo(1);

        bus.ping();

        assertThat(bus.subscriberCount()).isZero();
    }

    @Test
    void attachingUnderLoadLosesNothingAndDuplicatesNothing() throws Exception {
        StreamBus bus = new StreamBus();
        bus.startTurn();
        var latch = new CountDownLatch(1);
        var publisher = Thread.ofVirtual().start(() -> {
            for (int i = 0; i < 200; i++) {
                bus.publish("patch", "n" + i);
            }
            latch.countDown();
        });

        var joiner = new RecordingSink();
        bus.attach(joiner, 0);
        assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        publisher.join();

        eventually(() -> joiner.received.size() >= 1);
        Thread.sleep(200);
        assertThat(joiner.received).doesNotHaveDuplicates();
    }

    @Test
    void aHeartbeatThatFailsDetachesOnlyThatClient() {
        StreamBus bus = new StreamBus();
        var alive = new RecordingSink();
        var dead = new RecordingSink() {
            @Override
            public void heartbeat() {
                goAway();
            }
        };
        bus.attach(alive, 0);
        bus.attach(dead, 0);

        bus.ping();

        assertThat(bus.subscriberCount()).isEqualTo(1);
        assertThat(alive.heartbeats.get()).isEqualTo(1);
        bus.ping();
        assertThat(bus.subscriberCount()).isEqualTo(1);
        assertThat(alive.heartbeats.get()).isEqualTo(2);
    }

    @Test
    void aHeartbeatThatThrowsDetachesTheClient() {
        StreamBus bus = new StreamBus();
        var broken = new RecordingSink() {
            @Override
            public void heartbeat() {
                throw new IllegalStateException("socket closed");
            }
        };
        bus.attach(broken, 0);

        bus.ping();

        assertThat(bus.subscriberCount()).isZero();
        assertThat(broken.isClosed()).as("closed, so the browser sees the stream end").isTrue();
    }

    @Test
    void aSendThatThrowsEndsThatPagesStream() throws Exception {
        StreamBus bus = new StreamBus();
        var broken = new RecordingSink() {
            @Override
            public void send(String event, long id, Object data) {
                throw new IllegalStateException("cannot write");
            }
        };
        bus.attach(broken, 0);

        bus.publish("patch", "x");

        eventually(broken::isClosed);
        assertThat(bus.subscriberCount()).isZero();
    }

    @Test
    void aClientThatGoesAwayIsDetachedAtOnce() throws Exception {
        StreamBus bus = new StreamBus();
        var page = new RecordingSink();
        bus.attach(page, 0);

        page.goAway();
        bus.publish("patch", "after");
        Thread.sleep(100);

        assertThat(bus.subscriberCount()).isZero();
        assertThat(page.received).isEmpty();
    }

    @Test
    void aClientGoneDuringThePreludeIsNeverSubscribed() {
        StreamBus bus = new StreamBus();
        var page = new RecordingSink() {
            @Override
            public void send(String event, long id, Object data) {
                super.send(event, id, data);
                goAway();
            }
        };

        bus.attach(page, 0, List.of(new StreamBus.Event(0, "patch", "first"), new StreamBus.Event(0, "patch", "second")));

        assertThat(bus.subscriberCount()).isZero();
        assertThat(page.received).containsExactly("patch|first");
    }

    @Test
    void thePreludeThenTheReplayThenTheLiveFeedArriveInOrder() throws Exception {
        StreamBus bus = new StreamBus();
        bus.startTurn();
        bus.publish("patch", "a");
        long seen = bus.lastSeq();
        bus.publish("patch", "b");
        bus.publish("patch", "c");

        var page = new RecordingSink();
        bus.attach(page, seen, List.of(new StreamBus.Event(0, "patch", "catch-up")));
        bus.publish("patch", "live");

        eventually(() -> page.received.size() >= 4);
        assertThat(page.received).containsExactly("patch|catch-up", "patch|b", "patch|c", "patch|live");
        assertThat(page.ids).containsExactly(0L, seen + 1, seen + 2, seen + 3);
    }

    @Test
    void aSecondClientOnTheSameChannelGetsTheSameFrames() throws Exception {
        StreamBus bus = new StreamBus();
        bus.startTurn();
        var first = new RecordingSink();
        var second = new RecordingSink();
        bus.attach(first, bus.lastSeq());
        bus.attach(second, bus.lastSeq());

        bus.publish("patch", "one");
        bus.publish("done", "");
        bus.publishTo(first, "patch", "only-first");
        bus.publish("patch", "two");

        eventually(() -> first.received.size() >= 4 && second.received.size() >= 3);
        Thread.sleep(50);
        assertThat(first.received).containsExactly("patch|one", "done|", "patch|only-first", "patch|two");
        assertThat(second.received).containsExactly("patch|one", "done|", "patch|two");
        assertThat(second.ids).containsExactly(first.ids.get(0), first.ids.get(1), first.ids.get(3));
    }

    @Test
    void closingAllEndsEveryClientsStream() {
        StreamBus bus = new StreamBus();
        var first = new RecordingSink();
        var second = new RecordingSink();
        bus.attach(first, 0);
        bus.attach(second, 0);

        bus.closeAll();

        assertThat(bus.subscriberCount()).isZero();
        assertThat(first.isClosed()).isTrue();
        assertThat(second.isClosed()).isTrue();
    }
}
