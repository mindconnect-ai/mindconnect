package ai.mindconnect.demo.session;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSteering;
import ai.mindconnect.agent.session.api.domain.StoredMessage;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Sessions and their messages in a store of the program's own instead of the shipped ones. The reader
 * learns the two ports to implement — {@code SessionRepository} for the sessions, {@code
 * SessionMessageRepository} for their messages — and how to hand them to {@code SessionRuntimeBuilder}:
 * a small plugin that provides them, as {@code FileSessionRepositoryPlugin} does for files. The store
 * here is two maps, one method per port method; a real one makes the same calls on its database, and
 * makes each of them one transaction where the comment of the port asks for "one step".
 *
 * <p>Prints each write as the runtime makes it ({@code [store] …}), the answer, and then the
 * conversation read back from the program's own map: the session and its messages are there.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.OwnStorageDemo}
 */
public final class OwnStorageDemo {

    private OwnStorageDemo() {
    }

    /** The program's own store, for one namespace. Synchronized: each method is one step. */
    static final class UserStore implements SessionRepository, SessionMessageRepository {

        final Map<SessionId, Session> sessions = new HashMap<>();
        final Map<SessionId, List<StoredMessage>> messages = new HashMap<>();
        private final Map<SessionId, SessionSteering> steering = new HashMap<>();
        /** One counter for every session: a place is never given twice. */
        private long lastPlace;

        @Override
        public synchronized Session create(Session session) {
            if (sessions.putIfAbsent(session.id(), session) != null) {
                throw new IllegalStateException("There is a session " + session.id().value() + " already");
            }
            System.out.println("[store] create session " + session.id().value());
            return session;
        }

        @Override
        public synchronized Optional<Session> find(SessionId id) {
            return Optional.ofNullable(sessions.get(id));
        }

        @Override
        public synchronized Optional<Session> update(SessionId id, UnaryOperator<Session> change) {
            return Optional.ofNullable(sessions.computeIfPresent(id, (key, session) -> change.apply(session)));
        }

        @Override
        public synchronized List<Session> findByUser(UserId user) {
            return sessions.values().stream().filter(session -> user.equals(session.userId()) && session.parentId() == null)
                    .sorted(Comparator.comparing(Session::createdAt).reversed()).toList();
        }

        @Override
        public synchronized List<Session> findByParent(SessionId parent) {
            return sessions.values().stream().filter(session -> parent.equals(session.parentId()))
                    .sorted(Comparator.comparing(Session::createdAt)).toList();
        }

        @Override
        public synchronized List<Session> findAll() {
            return sessions.values().stream().sorted(Comparator.comparing(Session::createdAt)).toList();
        }

        @Override
        public synchronized boolean delete(SessionId id) {
            return sessions.remove(id) != null;
        }

        @Override
        public synchronized SessionSteering findSteering(SessionId id) {
            return steering.getOrDefault(id, SessionSteering.none(id));
        }

        @Override
        public synchronized SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change) {
            return steering.compute(id, (key, kept) -> change.apply(kept == null ? SessionSteering.none(id) : kept));
        }

        @Override
        public synchronized List<StoredMessage> findBySession(SessionId session) {
            return List.copyOf(messages.getOrDefault(session, List.of()));
        }

        @Override
        public synchronized List<StoredMessage> append(SessionId session, List<TurnMessage> added) {
            List<StoredMessage> stored = added.stream().map(message -> new StoredMessage(
                    message.id() == null ? message.stored(UUID.randomUUID().toString()) : message,
                    ++lastPlace, Instant.now())).toList();
            messages.computeIfAbsent(session, key -> new ArrayList<>()).addAll(stored);
            System.out.println("[store] append " + stored.size() + " message(s) to " + session.value());
            return stored;
        }

        @Override
        public synchronized void restore(SessionId session, List<StoredMessage> restored) {
            List<StoredMessage> log = messages.computeIfAbsent(session, key -> new ArrayList<>());
            log.addAll(restored);
            log.sort(Comparator.comparingLong(StoredMessage::sequence));
            restored.forEach(message -> lastPlace = Math.max(lastPlace, message.sequence()));
        }

        @Override
        public synchronized Optional<StoredMessage> update(SessionId session, String messageId,
                                                           UnaryOperator<TurnMessage> change) {
            List<StoredMessage> log = messages.getOrDefault(session, List.of());
            for (int i = 0; i < log.size(); i++) {
                StoredMessage kept = log.get(i);
                if (messageId.equals(kept.message().id())) {
                    StoredMessage changed = new StoredMessage(change.apply(kept.message()), kept.sequence(), kept.storedAt());
                    log.set(i, changed);
                    return Optional.of(changed);
                }
            }
            return Optional.empty();
        }

        @Override
        public synchronized int deleteRange(SessionId session, long from, long to) {
            List<StoredMessage> log = messages.getOrDefault(session, new ArrayList<>());
            int before = log.size();
            log.removeIf(message -> message.sequence() >= from && message.sequence() <= to);
            return before - log.size();
        }

        @Override
        public synchronized void deleteBySession(SessionId session) {
            messages.remove(session);
        }
    }

    public static void main(String[] args) {
        UserStore store = new UserStore();
        AgentDefinition assistant = AgentDefinition.of("assistant", "Answers briefly.", "You answer in one sentence.");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                // In place of the sessions in memory: the program's own store, for both ports.
                .plugin(new Plugin() {
                    @Override
                    public String name() {
                        return "user-store";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(SessionRepository.class, () -> store);
                        registry.provide(SessionMessageRepository.class, () -> store);
                    }
                })
                .build()) {
            Session session = runtime.openSession(assistant);
            String question = "What is the capital of Australia?";
            System.out.println("> " + question);
            System.out.println(runtime.ask(session, question));

            System.out.println("In my store: " + store.sessions.size() + " session, its messages:");
            store.messages.get(session.id()).forEach(stored ->
                    System.out.println("  " + stored.sequence() + " " + stored.message().type() + ": " + stored.message().text()));
        }
    }
}
