package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;

/** The line of a session's turns keeps the turn that began last and those behind it, and nothing before. */
class SessionTurnOrderTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final String LINE = "session-turns:test:s1";

    private final SharedStateStore state = new InMemorySharedStateStore();
    private final SessionTurnOrder order = new SessionTurnOrder(state, ScopeSupplier.fixed(new Namespace("test")));

    @Test
    void after_many_finished_turns_the_line_keeps_no_more_than_the_last() {
        for (int i = 0; i < 200; i++) {
            TurnId turn = TurnId.of("t" + i);
            assertThat(order.enqueue(SESSION, turn)).isEqualTo(i == 0 ? Optional.empty() : Optional.of(TurnId.of("t" + (i - 1))));
            order.began(SESSION, turn);
            assertThat(state.all(LINE)).hasSizeLessThanOrEqualTo(3);
        }
        assertThat(state.all(LINE)).containsOnlyKeys("begun", "head");
        assertThat(order.last(SESSION)).contains(TurnId.of("t199"));
        assertThat(order.lastBegun(SESSION)).contains(TurnId.of("t199"));
    }

    @Test
    void the_turns_that_stand_in_line_keep_their_order_when_the_line_is_cut() {
        for (String turn : List.of("a", "b", "c", "d")) {
            order.enqueue(SESSION, TurnId.of(turn));
        }
        order.began(SESSION, TurnId.of("a"));
        order.began(SESSION, TurnId.of("b"));

        assertThat(order.last(SESSION)).contains(TurnId.of("d"));
        assertThat(order.before(SESSION, TurnId.of("c"))).contains(TurnId.of("b"));
        assertThat(order.before(SESSION, TurnId.of("d"))).contains(TurnId.of("c"));
        assertThat(order.before(SESSION, TurnId.of("b"))).isEmpty();
        assertThat(order.enqueue(SESSION, TurnId.of("e"))).contains(TurnId.of("d"));
        assertThat(state.all(LINE)).containsOnlyKeys("begun", "head", "after:b", "after:c", "after:d");
    }

    @Test
    void a_line_written_before_lines_were_cut_reads_as_before_and_is_cut_when_a_turn_begins() {
        state.put(LINE, "after:first", "t1");
        state.put(LINE, "after:t1", "t2");
        state.put(LINE, "after:t2", "t3");
        state.put(LINE, "last", "t2");          // a hint that lags behind, as it may
        state.put(LINE, "begun", "t2");

        assertThat(order.last(SESSION)).contains(TurnId.of("t3"));
        assertThat(order.enqueue(SESSION, TurnId.of("t4"))).contains(TurnId.of("t3"));
        order.began(SESSION, TurnId.of("t3"));

        assertThat(state.all(LINE)).isEqualTo(Map.of("begun", "t3", "head", "t3", "after:t3", "t4"));
        assertThat(order.last(SESSION)).contains(TurnId.of("t4"));
    }

    /**
     * Turns are lined up from many threads while the turns at the front begin one after the other and
     * cut the line under them: every turn gets one place, and the place it was told is its place.
     */
    @Test
    void turns_lined_up_while_the_line_is_cut_each_get_one_place() throws Exception {
        List<TurnId> front = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            front.add(TurnId.of("f" + i));
            order.enqueue(SESSION, front.getLast());
        }
        Map<String, Optional<TurnId>> told = new ConcurrentHashMap<>();
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> threads = new ArrayList<>();
        threads.add(Thread.ofPlatform().start(() -> {
            await(start);
            front.forEach(turn -> order.began(SESSION, turn));
        }));
        for (int t = 0; t < 8; t++) {
            int thread = t;
            threads.add(Thread.ofPlatform().start(() -> {
                await(start);
                for (int i = 0; i < 50; i++) {
                    TurnId turn = TurnId.of("n" + thread + "-" + i);
                    told.put(turn.value(), order.enqueue(SESSION, turn));
                }
            }));
        }
        start.countDown();
        for (Thread thread : threads) {
            thread.join(TimeUnit.SECONDS.toMillis(30));
        }

        List<String> line = new ArrayList<>(List.of("f99"));
        Map<String, Object> entries = state.all(LINE);
        Object next;
        while ((next = entries.get("after:" + line.getLast())) != null) {
            line.add(String.valueOf(next));
        }
        assertThat(line).hasSize(1 + 400).doesNotHaveDuplicates();
        for (int i = 1; i < line.size(); i++) {
            assertThat(told.get(line.get(i))).as("the place %s was told", line.get(i))
                    .contains(TurnId.of(line.get(i - 1)));
        }
        // Nothing of the line before the turn that began last is left, nor a place claimed in vain.
        assertThat(entries).hasSize(2 + 400);
    }

    private static void await(CountDownLatch start) {
        try {
            start.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
