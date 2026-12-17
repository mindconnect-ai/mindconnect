package ai.mindconnect.agent.session.service;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.common.NotFoundException;

/**
 * What every {@link SessionStore} does, whatever holds the messages. A store
 * that is replaced by another has to keep this, or the sessions written by
 * the one are not what the other reads.
 *
 */
public abstract class SessionStoreContract {

    /** A store of its own, empty, for the one test that asks. */
    protected abstract SessionStore store();

    /** The session repository under the store {@link #store()} made last: where a session is deleted. */
    protected abstract SessionRepository sessions();

    private static Session aSession(String id) {
        return new Session(SessionId.of(id), UserId.of("ada"), Optional.empty(), null, Map.of("cwd", "/tmp/project"),
                Instant.parse("2026-11-25T10:00:00Z"));
    }

    @Test
    void a_session_comes_back_as_it_was_created_and_is_created_once() {
        SessionStore store = store();
        Session session = aSession("s1");

        store.insert(session);

        assertThat(store.findById(session.id())).contains(session);
        assertThatThrownBy(() -> store.insert(session)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_session_is_changed_in_place() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);

        Session changed = store.update(session.id(), s -> s.withMetadata("title", "Pictures")).orElseThrow();

        assertThat(changed.metadata()).containsEntry("title", "Pictures").containsEntry("cwd", "/tmp/project");
        assertThat(store.findById(session.id())).contains(changed);
    }

    @Test
    void append_gives_every_message_an_id_and_keeps_the_order() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);

        List<TurnMessage> first = store.append(session.id(), List.of(
                TurnMessage.user(List.of(new ContentPart.Text("Hello"))).inTurn(TurnId.of("t1")),
                TurnMessage.assistant("Hello back").inTurn(TurnId.of("t1"))));
        List<TurnMessage> second = store.append(session.id(), List.of(
                TurnMessage.user(List.of(new ContentPart.Text("Again"))).inTurn(TurnId.of("t2"))));

        assertThat(first).extracting(TurnMessage::id).doesNotContainNull().doesNotHaveDuplicates();
        assertThat(store.findMessages(session.id())).extracting(TurnMessage::id).containsExactly(
                first.get(0).id(), first.get(1).id(), second.get(0).id());
        assertThat(store.findMessages(session.id())).extracting(TurnMessage::text)
                .containsExactly("Hello", "Hello back", "Again");
    }

    @Test
    void what_was_appended_comes_back_as_it_was_written() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        List<TurnMessage> written = List.of(
                TurnMessage.user(List.of(new ContentPart.Text("What is on this?"),
                        ContentPart.Image.of(new ContentPart.MediaSource.Url("https://example.org/a.png"))))
                        .inTurn(TurnId.of("t1")),
                TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of("command", "ls"))))
                        .inTurn(TurnId.of("t1")),
                TurnMessage.toolResult("c1", "bash", "a.png", false).inTurn(TurnId.of("t1")),
                TurnMessage.assistant("A picture.").inTurn(TurnId.of("t1")));

        List<TurnMessage> stored = store.append(session.id(), written);

        assertThat(store.findMessages(session.id())).isEqualTo(stored);
        assertThat(stored).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id").isEqualTo(written);
    }

    @Test
    void the_messages_of_one_turn_are_those_the_turn_wrote() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        store.append(session.id(), List.of(
                TurnMessage.user(List.of(new ContentPart.Text("one"))).inTurn(TurnId.of("t1")),
                TurnMessage.user(List.of(new ContentPart.Text("two"))).inTurn(TurnId.of("t2")),
                TurnMessage.assistant("two back").inTurn(TurnId.of("t2"))));

        assertThat(store.findMessages(session.id(), TurnId.of("t2")))
                .extracting(TurnMessage::text).containsExactly("two", "two back");
    }

    @Test
    void a_turn_read_finds_its_messages_among_those_of_a_turn_beside_it_also_after_a_change_and_a_removal() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        TurnId lead = TurnId.of("t1");
        TurnId background = TurnId.of("t2");
        List<TurnMessage> stored = new ArrayList<>();
        for (String said : List.of("one", "two", "three")) {
            stored.addAll(store.append(session.id(), List.of(TurnMessage.assistant("lead " + said).inTurn(lead))));
            stored.addAll(store.append(session.id(), List.of(TurnMessage.assistant("background " + said).inTurn(background))));
        }
        stored.addAll(store.append(session.id(), List.of(TurnMessage.assistant("of no turn"))));

        assertThat(store.findMessages(session.id(), lead)).extracting(TurnMessage::text)
                .containsExactly("lead one", "lead two", "lead three");
        assertThat(store.getHistory(session.id(), background)).extracting(entry -> entry.message().text())
                .containsExactly("background one", "background two", "background three");
        assertThat(store.getHistory(session.id(), background)).extracting(StoredMessage::sequence).isSorted();
        assertThat(store.findMessages(session.id(), TurnId.of("t3"))).isEmpty();

        store.updateMessageMetadata(session.id(), stored.get(2).id(), metadata -> {
            Map<String, Object> changed = new HashMap<>(metadata);
            changed.put("seen", true);
            return changed;
        });
        assertThat(store.findMessages(session.id(), lead)).extracting(TurnMessage::text)
                .containsExactly("lead one", "lead two", "lead three");
        assertThat(store.findMessages(session.id(), lead).get(1).metadata()).containsEntry("seen", true);

        long fromSecond = store.getHistory(session.id(), lead).get(1).sequence();
        store.deleteRange(session.id(), fromSecond, Long.MAX_VALUE);
        assertThat(store.findMessages(session.id(), lead)).extracting(TurnMessage::text).containsExactly("lead one");
        assertThat(store.findMessages(session.id(), background)).extracting(TurnMessage::text)
                .containsExactly("background one");
    }

    @Test
    void a_session_holds_only_its_own_messages() {
        SessionStore store = store();
        Session one = aSession("s1");
        Session other = aSession("s2");
        store.insert(one);
        store.insert(other);

        store.append(one.id(), List.of(TurnMessage.assistant("to one")));
        store.append(other.id(), List.of(TurnMessage.assistant("to the other")));

        assertThat(store.findMessages(one.id())).extracting(TurnMessage::text).containsExactly("to one");
        assertThat(store.findMessages(other.id())).extracting(TurnMessage::text).containsExactly("to the other");
    }

    @Test
    void a_change_of_metadata_changes_that_message_and_keeps_what_it_said() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        List<TurnMessage> stored = store.append(session.id(), List.of(
                TurnMessage.toolResult("c1", "bash", "a long listing", false),
                TurnMessage.assistant("Done.")));

        TurnMessage changedTo = store.updateMessageMetadata(session.id(), stored.get(0).id(), metadata -> {
            Map<String, Object> changed = new HashMap<>(metadata);
            changed.put(SessionStore.COMPRESSED, "[removed]");
            return changed;
        });

        List<TurnMessage> read = store.findMessages(session.id());
        assertThat(changedTo).isEqualTo(read.get(0));
        assertThat(read.get(0).id()).isEqualTo(stored.get(0).id());
        assertThat(read.get(0).text()).isEqualTo("a long listing");
        assertThat(read.get(0).metadata()).containsEntry(SessionStore.COMPRESSED, "[removed]")
                .containsEntry("callId", "c1");
        assertThat(read.get(1)).isEqualTo(stored.get(1));
    }

    @Test
    void of_answers_written_onto_one_question_at_once_the_first_counts_and_every_writer_reads_it() throws Exception {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        TurnMessage question = store.append(session.id(),
                List.of(TurnMessage.interruption(ToolCall.of("c1", "bash", Map.of()), Interruption.TOOL_APPROVAL, Map.of()))).get(0);
        int writers = 8;
        CountDownLatch together = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(writers);
        try {
            List<Future<TurnMessage>> written = new ArrayList<>();
            for (int i = 0; i < writers; i++) {
                String answerId = "a" + i;
                written.add(threads.submit(() -> {
                    together.await();
                    return store.updateMessageMetadata(session.id(), question.id(), metadata ->
                            question.withMetadata(metadata).withInterruptionAnswer(answerId,
                                    InterruptionAnswer.approve("c1"), Instant.parse("2026-12-01T10:00:00Z"), false)
                                    .metadata());
                }));
            }
            together.countDown();

            List<TurnMessage> read = new ArrayList<>();
            for (Future<TurnMessage> writer : written) {
                read.add(writer.get(10, TimeUnit.SECONDS));
            }
            TurnMessage kept = store.findMessages(session.id()).get(0);
            assertThat(kept.interruptionAnswerId()).isPresent();
            // Whoever wrote first reads its own answer back, and so does everybody after it.
            assertThat(read).containsOnly(kept);
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    void a_message_appended_with_an_id_keeps_it() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);

        TurnMessage stored = store.append(session.id(),
                List.of(TurnMessage.assistant("from before").stored("m-earlier"))).get(0);

        // Metadata and traces name messages by their id: a session moved from elsewhere keeps them.
        assertThat(stored.id()).isEqualTo("m-earlier");
        assertThat(store.findMessages(session.id())).extracting(TurnMessage::id).containsExactly("m-earlier");
    }

    @Test
    void the_history_gives_each_message_its_place_in_order() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        List<TurnMessage> stored = store.append(session.id(), List.of(
                TurnMessage.user(List.of(new ContentPart.Text("one"))),
                TurnMessage.assistant("two"),
                TurnMessage.user(List.of(new ContentPart.Text("three")))));

        List<StoredMessage> history = store.getHistory(session.id());

        assertThat(history).extracting(StoredMessage::message).isEqualTo(stored);
        assertThat(history).extracting(StoredMessage::sequence).isSorted().doesNotHaveDuplicates();
        assertThat(history.get(0).sequence()).isPositive();
    }

    @Test
    void removing_from_a_place_on_takes_those_messages_and_no_place_is_given_twice() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        store.append(session.id(), List.of(TurnMessage.assistant("one"), TurnMessage.assistant("two"),
                TurnMessage.assistant("three")));
        long second = store.getHistory(session.id()).get(1).sequence();

        int removed = store.deleteRange(session.id(), second, Long.MAX_VALUE);
        store.append(session.id(), List.of(TurnMessage.assistant("four")));

        assertThat(removed).isEqualTo(2);
        List<StoredMessage> history = store.getHistory(session.id());
        assertThat(history).extracting(entry -> entry.message().text()).containsExactly("one", "four");
        // Whoever removed the end and still holds those places must not address a message that came later.
        assertThat(history.get(1).sequence()).isGreaterThan(second);
    }

    @Test
    void removing_a_range_takes_only_the_messages_in_it() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        store.append(session.id(), List.of(TurnMessage.assistant("one"), TurnMessage.assistant("two"),
                TurnMessage.assistant("three")));
        long second = store.getHistory(session.id()).get(1).sequence();

        assertThat(store.deleteRange(session.id(), second, second)).isEqualTo(1);

        assertThat(store.findMessages(session.id())).extracting(TurnMessage::text).containsExactly("one", "three");
    }

    @Test
    void removing_all_messages_leaves_the_session_and_the_others() {
        SessionStore store = store();
        Session one = aSession("s1");
        Session other = aSession("s2");
        store.insert(one);
        store.insert(other);
        store.append(one.id(), List.of(TurnMessage.assistant("to one")));
        store.append(other.id(), List.of(TurnMessage.assistant("to the other")));

        store.deleteMessages(one.id());

        assertThat(store.findMessages(one.id())).isEmpty();
        assertThat(store.findById(one.id())).isPresent();
        assertThat(store.findMessages(other.id())).extracting(TurnMessage::text).containsExactly("to the other");
    }

    @Test
    void a_session_that_is_not_there_has_no_messages_and_takes_none() {
        SessionStore store = store();
        SessionId missing = SessionId.of("nobody");

        assertThat(store.findById(missing)).isEmpty();
        assertThat(store.findMessages(missing)).isEmpty();
        assertThatThrownBy(() -> store.append(missing, List.of(TurnMessage.assistant("lost"))))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> store.updateMessageMetadata(missing, "m1", metadata -> metadata))
                .isInstanceOf(NotFoundException.class);
        assertThat(store.update(missing, s -> s)).isEmpty();
    }

    @Test
    void a_message_that_is_not_there_cannot_be_changed() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);

        assertThatThrownBy(() -> store.updateMessageMetadata(session.id(), "no-such-message", metadata -> metadata))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static WaitingMessage aSteering(String id, String turnId, String text) {
        return new WaitingMessage(id, WaitingMessage.Kind.STEERING, TurnId.of(turnId), List.of(ai.mindconnect.agent.loop.domain.ContentPart.text(text)),
                Instant.parse("2026-11-29T10:00:00Z"));
    }

    @Test
    void a_steering_message_with_an_image_is_kept_as_it_was_said() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        List<ai.mindconnect.agent.loop.domain.ContentPart> said = List.of(ai.mindconnect.agent.loop.domain.ContentPart.text("Mind this chart."),
                ai.mindconnect.agent.loop.domain.ContentPart.Image.of(new byte[]{1, 2, 3}, "image/png"),
                new ai.mindconnect.agent.loop.domain.ContentPart.Document(new ai.mindconnect.agent.loop.domain.ContentPart.MediaSource.FileId("f1"), "terms.pdf"));
        WaitingMessage message = new WaitingMessage("m1", WaitingMessage.Kind.STEERING, TurnId.of("t1"), said,
                Instant.parse("2026-11-29T10:00:00Z"));

        store.updateSteering(session.id(), steering -> steering.with(message));

        assertThat(store.getSteering(session.id()).waiting()).containsExactly(message);
    }

    @Test
    void steering_messages_wait_in_order_until_they_are_taken() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);

        assertThat(store.getSteering(session.id()).waiting()).isEmpty();
        store.updateSteering(session.id(), steering -> steering.with(aSteering("m1", "t1", "Skip vendor C.")));
        store.updateSteering(session.id(), steering -> steering.with(aSteering("m2", "t1", "And vendor D.")));

        assertThat(store.getSteering(session.id()).waiting()).extracting(WaitingMessage::text)
                .containsExactly("Skip vendor C.", "And vendor D.");
        SessionSteering taken = store.updateSteering(session.id(), steering -> steering.without(message -> true));
        assertThat(taken.waiting()).isEmpty();
        assertThat(store.getSteering(session.id()).waiting()).isEmpty();
    }

    @Test
    void a_closed_turn_takes_no_steering_message_and_keeps_what_waited_for_it_to_be_handed_on() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        store.updateSteering(session.id(), steering -> steering.with(aSteering("m1", "t1", "late")));
        store.updateSteering(session.id(), steering -> steering.with(aSteering("m2", "t2", "for the next")));

        SessionSteering closed = store.updateSteering(session.id(), steering -> steering.closedFor(TurnId.of("t1")));

        assertThat(closed.accepts(TurnId.of("t1"))).isFalse();
        assertThat(closed.accepts(TurnId.of("t2"))).isTrue();
        assertThat(store.getSteering(session.id()).waiting()).extracting(WaitingMessage::id)
                .containsExactly("m1", "m2");
    }

    @Test
    void two_who_take_the_steering_messages_at_once_each_get_a_message_only_once() throws Exception {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        for (int i = 0; i < 20; i++) {
            WaitingMessage message = aSteering("m" + i, "t1", "message " + i);
            store.updateSteering(session.id(), steering -> steering.with(message));
        }
        List<String> taken = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> takes = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                takes.add(pool.submit(() -> {
                    AtomicReference<List<WaitingMessage>> mine = new AtomicReference<>(List.of());
                    store.updateSteering(session.id(), steering -> {
                        // Two at most per take, so the takes really share the messages out.
                        List<WaitingMessage> some = steering.waiting().stream().limit(2).toList();
                        mine.set(some);
                        return steering.without(some::contains);
                    });
                    mine.get().forEach(message -> taken.add(message.id()));
                }));
            }
            for (Future<?> take : takes) {
                take.get();
            }
        } finally {
            pool.shutdown();
        }

        assertThat(taken).hasSize(16).doesNotHaveDuplicates();
        assertThat(store.getSteering(session.id()).waiting()).hasSize(4);
    }

    @Test
    void a_deleted_session_takes_what_waited_for_it_along() {
        SessionStore store = store();
        Session session = aSession("s1");
        store.insert(session);
        store.updateSteering(session.id(), steering -> steering.with(aSteering("m1", "t1", "Skip vendor C.")));

        assertThat(sessions().deleteById(session.id())).isTrue();
        store.insert(session);

        assertThat(store.getSteering(session.id()).waiting()).isEmpty();
    }

    @Test
    void a_session_that_is_not_there_keeps_no_steering_message() {
        SessionStore store = store();

        assertThatThrownBy(() -> store.updateSteering(SessionId.of("nobody"),
                steering -> steering.with(aSteering("m1", "t1", "lost"))))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void a_session_without_a_user_is_in_no_users_list() {
        SessionStore store = store();
        store.insert(aSession("s1"));
        store.insert(new Session(SessionId.of("s2"), null, Optional.empty(), null, Map.of(), Instant.parse("2026-11-25T10:00:00Z")));

        assertThat(sessions().findByUser(UserId.of("ada"))).extracting(Session::id).containsExactly(SessionId.of("s1"));
    }

    @Test
    void a_users_list_holds_the_sessions_under_no_other_newest_first() {
        SessionStore store = store();
        store.insert(aSession("older", null, "2026-11-25T10:00:00Z"));
        store.insert(aSession("newer", null, "2026-11-26T10:00:00Z"));
        store.insert(aSession("child", "older", "2026-11-27T10:00:00Z"));

        assertThat(sessions().findByUser(UserId.of("ada"))).extracting(Session::id)
                .containsExactly(SessionId.of("newer"), SessionId.of("older"));
    }

    @Test
    void the_sessions_under_one_come_oldest_first_and_only_its_own() {
        SessionStore store = store();
        store.insert(aSession("parent", null, "2026-11-25T10:00:00Z"));
        store.insert(aSession("second", "parent", "2026-11-27T10:00:00Z"));
        store.insert(aSession("first", "parent", "2026-11-26T10:00:00Z"));
        store.insert(aSession("elsewhere", "first", "2026-11-28T10:00:00Z"));

        assertThat(sessions().findByParent(SessionId.of("parent"))).extracting(Session::id)
                .containsExactly(SessionId.of("first"), SessionId.of("second"));
        assertThat(sessions().findAll()).hasSize(4);
    }

    private static Session aSession(String id, String parent, String createdAt) {
        return new Session(SessionId.of(id), UserId.of("ada"), Optional.ofNullable(parent == null ? null : SessionId.of(parent)), null,
                Map.of(), Instant.parse(createdAt));
    }
}
