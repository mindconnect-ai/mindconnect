package ai.mindconnect.agent.management;

import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import java.nio.file.Path;
import ai.mindconnect.agent.session.domain.SessionSpec;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import java.util.Optional;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.management.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;

/** The management API over the same repositories the runtime's session store writes to. */
class RepositorySessionManagementTest {

    private static final UserId ADA = UserId.of("ada");
    private static final AgentDefinition HELPER = new AgentDefinition("helper", "Helps.", "You help.",
            ModelSettings.NONE, List.of(), 5, Map.of());

    private final SessionRepository sessions = new InMemorySessionRepository(ScopeSupplier.fixed(new Namespace("test")));
    private final InMemorySessionMessageRepository messages = new InMemorySessionMessageRepository(ScopeSupplier.fixed(new Namespace("test")), java.time.Clock.systemUTC());
    /** What the runtime does: the sessions and messages the management API is to find. */
    private final DefaultSessionStore runtime = new DefaultSessionStore(sessions, messages);
    private final AgentRepository agents = new InMemoryAgentRepository(ScopeSupplier.fixed(new Namespace("test")));
    /** The sessions a cleanup was told are gone. */
    private final List<Session> cleanedUp = new java.util.ArrayList<>();
    private final SessionManagement management = new RepositorySessionManagement(sessions, runtime, agents,
            SessionDirectoryPolicy.unrestricted(), List.of(cleanedUp::add),
                new ai.mindconnect.agent.management.SessionLifecycle(sessions, session -> java.util.Optional.empty(),
                        session -> List.of(),
                request -> { throw new UnsupportedOperationException("no turns here"); }));

    private Session open(String id, String user, String parent, String createdAt, Map<String, Object> metadata) {
        Session session = new Session(SessionId.of(id), UserId.of(user), Optional.ofNullable(parent == null ? null : SessionId.of(parent)),
                HELPER, metadata, Instant.parse(createdAt));
        runtime.create(session);
        return session;
    }

    @Test
    void a_users_sessions_are_listed_newest_first_and_without_those_under_another() {
        open("old", "ada", null, "2026-11-01T00:00:00Z", Map.of());
        open("new", "ada", null, "2026-11-03T00:00:00Z", Map.of());
        open("child", "ada", "new", "2026-11-04T00:00:00Z", Map.of());
        open("eves", "eve", null, "2026-11-05T00:00:00Z", Map.of());

        assertThat(management.list(ADA)).extracting(session -> session.id().value()).containsExactly("new", "old");
        assertThat(management.children(SessionId.of("new"))).extracting(session -> session.id().value())
                .containsExactly("child");
    }

    @Test
    void a_users_sessions_of_one_stored_agent_are_those_that_run_on_it() {
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));
        ManagedAgent lark = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("lark",
                "Larks.", "You know larks.", ModelSettings.NONE, List.of(), 5, Map.of())));
        management.useAgent(open("old-owl", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id(), owl.id());
        management.useAgent(open("lark", "ada", null, "2026-11-02T00:00:00Z", Map.of()).id(), lark.id());
        open("own", "ada", null, "2026-11-03T00:00:00Z", Map.of());
        management.useAgent(open("new-owl", "ada", null, "2026-11-04T00:00:00Z", Map.of()).id(), owl.id());
        management.useAgent(open("eves-owl", "eve", null, "2026-11-05T00:00:00Z", Map.of()).id(), owl.id());

        assertThat(management.list(ADA, owl.id())).extracting(session -> session.id().value())
                .containsExactly("new-owl", "old-owl");
    }

    @Test
    void an_approval_outweighs_a_question_and_nothing_open_waits_for_nobody() {
        SessionId id = SessionId.of("s1");

        assertThat(ManagedSession.Status.waitingFor(List.of())).isEmpty();
        assertThat(ManagedSession.Status.waitingFor(List.of(asked(Interruption.USER_INPUT, id, "c1"))))
                .contains(ManagedSession.Status.NEEDS_INPUT);
        assertThat(ManagedSession.Status.waitingFor(List.of(asked(Interruption.USER_INPUT, id, "c1"),
                asked(Interruption.TOOL_APPROVAL, id, "c2")))).contains(ManagedSession.Status.NEEDS_APPROVAL);
    }

    @Test
    void a_session_shows_what_its_metadata_holds_and_what_it_lacks_reads_as_a_plain_chat() {
        open("plain", "ada", null, "2026-11-01T00:00:00Z", Map.of());
        open("set-up", "ada", null, "2026-11-02T00:00:00Z", Map.of(
                ManagedSession.TITLE, "Owls", ManagedSession.TYPE, "research",
                Session.WORKING_DIRECTORY, "/srv/owls",
                Session.ADDITIONAL_DIRECTORIES, List.of("/srv/shared")));

        assertThat(management.find(SessionId.of("plain"))).contains(new ManagedSession(SessionId.of("plain"), ADA,
                Optional.empty(), Optional.of(new SessionAgent.Own(HELPER, null)), Optional.empty(), ManagedSession.CHAT, ManagedSession.Status.IDLE, SessionDirectories.NONE,
                Instant.parse("2026-11-01T00:00:00Z"), Map.of()));
        assertThat(management.find(SessionId.of("set-up"))).contains(new ManagedSession(SessionId.of("set-up"), ADA,
                Optional.empty(), Optional.of(new SessionAgent.Own(HELPER, null)), Optional.of("Owls"), "research", ManagedSession.Status.IDLE,
                new SessionDirectories(Optional.of(Path.of("/srv/owls")), List.of(Path.of("/srv/shared"))), Instant.parse("2026-11-02T00:00:00Z"),
                Map.of(ManagedSession.TITLE, "Owls", ManagedSession.TYPE, "research",
                        Session.WORKING_DIRECTORY, "/srv/owls",
                        Session.ADDITIONAL_DIRECTORIES, List.of("/srv/shared"))));
    }

    @Test
    void what_is_changed_here_is_what_the_runtime_finds() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        AgentDefinition other = new AgentDefinition("other", "Else.", "You do else.", ModelSettings.NONE,
                List.of(), 5, Map.of());

        management.rename(id, "Owls");
        management.changeDirectories(id, new SessionDirectories(Optional.of(Path.of("/srv/owls")), List.of()));
        management.setMetadata(id, "chat.pinned", true);
        ManagedSession changed = management.changeAgent(id, other);

        assertThat(changed.title()).contains("Owls");
        assertThat(changed.agent()).contains(new SessionAgent.Own(other, null));
        assertThat(changed.metadata()).containsEntry("chat.pinned", true);
        Session found = runtime.find(id).orElseThrow();
        assertThat(found.agent()).isEqualTo(other);
        assertThat(found.metadata()).containsEntry(ManagedSession.TITLE, "Owls")
                .containsEntry(Session.WORKING_DIRECTORY, "/srv/owls");
        // Taking the working directory away leaves no entry behind.
        assertThat(management.changeDirectories(id, SessionDirectories.NONE).directories())
                .isEqualTo(SessionDirectories.NONE);
        assertThat(runtime.find(id).orElseThrow().metadata()).doesNotContainKey(Session.WORKING_DIRECTORY);
        assertThatThrownBy(() -> management.rename(SessionId.of("unknown"), "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_session_follows_the_managed_agent_it_refers_to_until_it_is_given_a_definition_of_its_own() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl", "Owls.", "You know owls.",
                ModelSettings.NONE, List.of(), 5, Map.of())));
        assertThat(management.find(id).orElseThrow().agent()).contains(new SessionAgent.Own(HELPER, null));

        assertThat(management.useAgent(id, owl.id()).agent()).contains(new SessionAgent.Ref(owl.id()));
        assertThat(management.agentOf(id)).contains(owl.definition());
        AgentDefinition edited = new AgentDefinition("owl", "Owls.", "You know barn owls.", ModelSettings.NONE,
                List.of(), 5, Map.of());
        agents.update(owl.id(), agent -> agent.withDefinition(edited));
        assertThat(management.agentOf(id)).as("the agent as it stands now").contains(edited);

        // A definition of its own: the managed agent is where it came from, and no longer followed.
        assertThat(management.changeAgent(id, HELPER).agent()).contains(new SessionAgent.Own(HELPER, owl.id()));
        assertThat(management.agentOf(id)).contains(HELPER);

        // An agent that is gone leaves the session what it last ran on.
        management.useAgent(id, owl.id());
        agents.delete(owl.id());
        assertThat(management.agentOf(id)).contains(edited);
        assertThatThrownBy(() -> management.useAgent(id, owl.id())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_turn_submitted_on_the_current_agent_runs_on_the_stored_agent_as_last_edited() {
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));
        List<TurnRequest> submitted = new java.util.ArrayList<>();
        SessionManagement submitting = new RepositorySessionManagement(sessions, runtime, agents,
                SessionDirectoryPolicy.unrestricted(), List.of(),
                new SessionLifecycle(sessions, session -> java.util.Optional.empty(), session -> List.of(),
                        request -> {
                            submitted.add(request);
                            return TurnId.of("t1");
                        }));
        SessionId id = submitting.open(submitting.specOn(ADA, owl.id())).id();
        AgentDefinition edited = new AgentDefinition("owl", "Owls.", "You know barn owls.", ModelSettings.NONE,
                List.of(), 5, Map.of());
        agents.update(owl.id(), agent -> agent.withDefinition(edited));

        TurnRequest request = TurnRequest.text(id, "Hoo?");
        assertThat(submitting.submitOnCurrentAgent(request)).isEqualTo(TurnId.of("t1"));

        assertThat(submitted).containsExactly(request);
        // The runtime finds the edited agent, and the session still follows the stored one.
        assertThat(runtime.find(id).orElseThrow().agent()).isEqualTo(edited);
        assertThat(submitting.find(id).orElseThrow().agent()).contains(new SessionAgent.Ref(owl.id()));
        assertThatThrownBy(() -> submitting.submitOnCurrentAgent(TurnRequest.text(SessionId.of("gone"), "?")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_session_opened_on_a_stored_agent_follows_it() {
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));

        ManagedSession opened = management.openOn(ADA, owl.id());

        assertThat(opened.userId()).isEqualTo(ADA);
        assertThat(opened.agent()).contains(new SessionAgent.Ref(owl.id()));
        assertThatThrownBy(() -> management.openOn(ADA, ai.mindconnect.agent.AgentId.of("no-such-agent")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_session_is_opened_on_an_agent_and_works_where_it_is_told_or_where_the_policy_puts_it() {
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));
        SessionDirectoryPolicy homes = new SessionDirectoryPolicy() {
            @Override
            public String admit(UserId user, String directory) {
                if (directory.startsWith("/etc")) {
                    throw new IllegalArgumentException(directory + " is not for users");
                }
                return directory;
            }

            @Override
            public Optional<String> ownDirectory(ManagedSession session) {
                return Optional.empty();
            }

            @Override
            public Optional<String> assign(UserId user, SessionId session) {
                return Optional.of("/home/" + user.value() + "/" + session.value());
            }
        };
        SessionManagement placing = new RepositorySessionManagement(sessions, runtime, agents,
            homes, List.of(cleanedUp::add),
                new ai.mindconnect.agent.management.SessionLifecycle(sessions, session -> java.util.Optional.empty(),
                        session -> List.of(),
                request -> { throw new UnsupportedOperationException("no turns here"); }));

        ManagedSession referring = placing.open(placing.specOn(ADA, owl.id()));
        assertThat(referring.agent()).contains(new SessionAgent.Ref(owl.id()));
        assertThat(referring.type()).isEqualTo(ManagedSession.CHAT);
        assertThat(referring.directories().workingDirectory()).contains(Path.of("/home/ada/" + referring.id().value()));
        // The runtime finds it, with the agent's definition to run on.
        assertThat(runtime.find(referring.id()).orElseThrow().agent()).isEqualTo(owl.definition());
        // Kept as a session on a stored agent has always been kept: the reference under these keys.
        assertThat(runtime.find(referring.id()).orElseThrow().metadata())
                .containsEntry("agentId", owl.id().value()).containsEntry("agent", "ref");
        assertThat(placing.list(ADA)).extracting(ManagedSession::id).containsExactly(referring.id());

        ManagedSession ofItsOwn = placing.open(SessionSpec.of(ADA, HELPER)
                .withMetadata(ManagedSession.TYPE, "research").withDirectories(new SessionDirectories(Optional.of(Path.of("/srv/owls")), List.of(Path.of("/srv/mice")))));
        assertThat(ofItsOwn.agent()).contains(new SessionAgent.Own(HELPER, null));
        assertThat(ofItsOwn.type()).isEqualTo("research");
        assertThat(ofItsOwn.directories()).isEqualTo(new SessionDirectories(Optional.of(Path.of("/srv/owls")), List.of(Path.of("/srv/mice"))));

        // Under another session: it may work where that one works, and it is listed under it.
        ManagedSession under = placing.open(SessionSpec.of(ADA, HELPER).childOf(referring.id())
                .inDirectory(referring.directories().workingDirectory().orElseThrow()));
        assertThat(under.parentId()).contains(referring.id());
        assertThat(placing.children(referring.id())).extracting(ManagedSession::id).containsExactly(under.id());

        assertThatThrownBy(() -> placing.specOn(ADA, AgentId.of("unknown"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> placing.open(SessionSpec.of(ADA, HELPER).inDirectory(Path.of("/etc")))).isInstanceOf(IllegalArgumentException.class);
        // A session runs on one agent: there is no spec without one.
        assertThatThrownBy(() -> SessionSpec.of(ADA, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_session_holds_one_file_of_a_name_and_gives_it_up_again() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        SessionAttachment owl = new SessionAttachment(Optional.of("f-1"), "owl.png", Optional.of("image/png"), 3, Optional.empty());
        SessionAttachment notes = new SessionAttachment(Optional.of("f-2"), "notes.docx", Optional.empty(), 9, Optional.of("/srv/ada/notes.docx"));

        management.attachFile(id, owl);
        assertThat(management.attachFile(id, notes).attachments()).containsExactly(owl, notes);
        SessionAttachment larger = new SessionAttachment(Optional.of("f-3"), "owl.png", Optional.of("image/png"), 30, Optional.empty());
        assertThat(management.attachFile(id, larger).attachments()).containsExactly(notes, larger);
        // The runtime finds them where it reads a session's attachments.
        assertThat(runtime.find(id).orElseThrow().metadata().get(ManagedSession.ATTACHMENTS))
                .isEqualTo(List.of(Map.of("id", "f-2", "name", "notes.docx", "sizeBytes", 9L,
                                "path", "/srv/ada/notes.docx"),
                        Map.of("id", "f-3", "name", "owl.png", "mediaType", "image/png", "sizeBytes", 30L)));

        assertThat(management.detachFile(id, "notes.docx").attachments()).containsExactly(larger);
        assertThat(management.detachFile(id, "unknown.txt").attachments()).containsExactly(larger);
    }

    @Test
    void a_new_directory_has_to_pass_the_policy_and_the_sessions_own_is_kept() {
        SessionDirectoryPolicy underSrv = new SessionDirectoryPolicy() {
            @Override
            public String admit(UserId user, String directory) {
                if (!directory.startsWith("/srv/")) {
                    throw new IllegalArgumentException(directory + " is outside /srv");
                }
                return directory;
            }

            @Override
            public Optional<String> ownDirectory(ManagedSession session) {
                return Optional.of("/home/" + session.userId().value() + "/" + session.id().value());
            }

            @Override
            public Optional<String> assign(UserId user, SessionId session) {
                return Optional.of("/home/" + user.value() + "/" + session.value());
            }
        };
        SessionManagement guarded = new RepositorySessionManagement(sessions, runtime, agents,
            underSrv, List.of(cleanedUp::add),
                new ai.mindconnect.agent.management.SessionLifecycle(sessions, session -> java.util.Optional.empty(),
                        session -> List.of(),
                request -> { throw new UnsupportedOperationException("no turns here"); }));
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();

        assertThat(guarded.changeDirectories(id, new SessionDirectories(Optional.of(Path.of("/srv/owls")), List.of(Path.of("/srv/mice"))))
                .directories()).isEqualTo(new SessionDirectories(Optional.of(Path.of("/srv/owls")), List.of(Path.of("/srv/mice"), Path.of("/home/ada/s1"))));
        assertThatThrownBy(() -> guarded.changeDirectories(id, new SessionDirectories(Optional.of(Path.of("/etc")), List.of())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("outside /srv");
        // Its own directory lies outside the root and still passes: as a held one, and as where it works.
        assertThat(guarded.changeDirectories(id, new SessionDirectories(Optional.of(Path.of("/home/ada/s1")), List.of())).directories())
                .isEqualTo(new SessionDirectories(Optional.of(Path.of("/home/ada/s1")), List.of()));
        assertThat(guarded.changeDirectories(id, SessionDirectories.NONE).directories())
                .isEqualTo(new SessionDirectories(Optional.empty(), List.of(Path.of("/home/ada/s1"))));
    }

    @Test
    void messages_are_read_in_order_and_deleted_from_one_on() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        runtime.append(id, List.of(
                TurnMessage.user(List.of(new ContentPart.Text("First question"))),
                TurnMessage.assistant("First answer"),
                TurnMessage.user(List.of(new ContentPart.Text("Second question"))),
                TurnMessage.assistant("Second answer")));

        List<ManagedMessage> said = management.messages(id);
        assertThat(said).extracting(ManagedMessage::sequence).containsExactly(1L, 2L, 3L, 4L);
        assertThat(said).extracting(message -> message.message().text())
                .containsExactly("First question", "First answer", "Second question", "Second answer");
        assertThat(said).allSatisfy(message -> assertThat(message.sentAt()).isNotNull());

        management.deleteFrom(id, 3);

        assertThat(runtime.messages(id)).extracting(TurnMessage::text).containsExactly("First question", "First answer");
    }

    @Test
    void messages_are_deleted_from_one_named_by_its_id_and_an_unknown_id_is_refused() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        runtime.append(id, List.of(TurnMessage.assistant("one"), TurnMessage.assistant("two"),
                TurnMessage.assistant("three")));
        String second = management.messages(id).get(1).id();

        assertThat(management.deleteFrom(id, second)).isEqualTo(2);

        assertThat(runtime.messages(id)).extracting(TurnMessage::text).containsExactly("one");
        assertThatThrownBy(() -> management.deleteFrom(id, "no-such-message"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no-such-message");
        assertThatThrownBy(() -> management.deleteFrom(SessionId.of("gone"), second))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_range_of_messages_is_deleted_by_their_places_and_counted() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        runtime.append(id, List.of(TurnMessage.assistant("one"), TurnMessage.assistant("two"),
                TurnMessage.assistant("three")));
        long second = management.messages(id).get(1).sequence();

        assertThat(management.deleteRange(id, second, second)).isEqualTo(1);

        assertThat(runtime.messages(id)).extracting(TurnMessage::text).containsExactly("one", "three");
    }

    @Test
    void deleting_a_session_takes_what_was_said_in_it_and_the_sessions_under_it() {
        SessionId top = open("top", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        SessionId child = open("child", "ada", "top", "2026-11-02T00:00:00Z", Map.of()).id();
        SessionId other = open("other", "ada", null, "2026-11-03T00:00:00Z", Map.of()).id();
        for (SessionId id : List.of(top, child, other)) {
            runtime.append(id, List.of(TurnMessage.assistant("Said in " + id.value())));
        }

        management.delete(top);
        management.delete(SessionId.of("never-there"));

        assertThat(management.list(ADA)).extracting(session -> session.id().value()).containsExactly("other");
        assertThat(management.find(child)).isEmpty();
        // Whoever keeps something per session hears of each one that went, the one under it first.
        assertThat(cleanedUp).extracting(session -> session.id().value()).containsExactly("child", "top");
        assertThat(messages.findBySession(child)).isEmpty();
        assertThat(runtime.messages(other)).hasSize(1);
    }

    /** The turn under way, per session, as the turn service would tell. */
    private final Map<SessionId, TurnStatus> running = new java.util.concurrent.ConcurrentHashMap<>();
    /** What waits for an answer in a session's tree, per session, as the turn service would tell. */
    private final Map<SessionId, List<Interruption>> open = new java.util.concurrent.ConcurrentHashMap<>();
    private final SessionLifecycle lifecycle = new SessionLifecycle(sessions,
            session -> Optional.ofNullable(running.get(session))
                    .map(status -> new Turn(TurnId.of("t1"), Optional.empty(), session, HELPER, status, List.of(), Optional.empty(), Optional.empty())),
            session -> open.getOrDefault(session, List.of()),
                request -> { throw new UnsupportedOperationException("no turns here"); });
    private final SessionManagement watched = new RepositorySessionManagement(sessions, runtime, agents,
            SessionDirectoryPolicy.unrestricted(), List.of(), lifecycle);

    private static Interruption asked(String kind, SessionId session, String callId) {
        return new Interruption("t2", session.value(), kind, new ToolCall(callId, "shell", Map.of()), Map.of());
    }

    private static Object kept(SessionRepository sessions, SessionId id) {
        return sessions.find(id).orElseThrow().metadata().get(ManagedSession.STATUS);
    }

    @Test
    void a_sessions_status_is_read_from_its_turn_and_what_waits_beneath_it() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();

        assertThat(watched.find(id).orElseThrow().status()).isEqualTo(ManagedSession.Status.IDLE);
        running.put(id, TurnStatus.RUNNING);
        assertThat(watched.find(id).orElseThrow().status()).isEqualTo(ManagedSession.Status.BUSY);
        open.put(id, List.of(asked(Interruption.USER_INPUT, id, "c1")));
        assertThat(watched.find(id).orElseThrow().status()).isEqualTo(ManagedSession.Status.NEEDS_INPUT);
        // An approval comes first: whoever answers it lets the rest go on.
        open.put(id, List.of(asked(Interruption.USER_INPUT, id, "c1"), asked(Interruption.TOOL_APPROVAL, id, "c2")));
        assertThat(watched.find(id).orElseThrow().status()).isEqualTo(ManagedSession.Status.NEEDS_APPROVAL);
    }

    @Test
    void an_approval_a_sub_session_asks_for_is_kept_as_the_status_of_the_session_at_the_top() {
        SessionId top = open("top", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        SessionId below = open("below", "ada", "top", "2026-11-01T00:01:00Z", Map.of()).id();
        running.put(top, TurnStatus.WAITING);
        open.put(top, List.of(asked(Interruption.TOOL_APPROVAL, below, "c1")));

        lifecycle.onEvent(SessionEvent.of(below, Optional.of(TurnId.of("t2")), Optional.of(TurnId.of("t1")), new SessionStreamEvent.Waiting()));

        assertThat(kept(sessions, top)).isEqualTo("NEEDS_APPROVAL");
        assertThat(kept(sessions, below)).isNull();
        assertThat(watched.list(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(ManagedSession.Status.NEEDS_APPROVAL);
    }

    @Test
    void a_sub_agent_in_the_background_that_asks_after_the_top_turn_ended_needs_an_approval() {
        SessionId top = open("top", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        SessionId below = open("below", "ada", "top", "2026-11-01T00:01:00Z", Map.of()).id();
        open.put(top, List.of(asked(Interruption.TOOL_APPROVAL, below, "c1")));

        lifecycle.onEvent(SessionEvent.of(below, Optional.of(TurnId.of("t2")), Optional.of(TurnId.of("t1")), new TurnInterruptionEvent.ApprovalRequested(
                "c1", "shell", Map.of(), below.value(), "t2")));

        assertThat(watched.list(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(ManagedSession.Status.NEEDS_APPROVAL);
    }

    @Test
    void a_session_needs_an_approval_until_the_last_one_is_answered_and_is_idle_again_once_nothing_runs()
            throws InterruptedException {
        SessionId top = open("top", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        List<SessionLifecycleEvent> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        watched.subscribe(ADA, told::add);
        running.put(top, TurnStatus.INTERRUPTED);
        open.put(top, List.of(asked(Interruption.TOOL_APPROVAL, top, "c1"), asked(Interruption.TOOL_APPROVAL, top, "c2")));
        lifecycle.onEvent(SessionEvent.of(top, Optional.of(TurnId.of("t1")), Optional.empty(), new SessionStreamEvent.Waiting()));

        open.put(top, List.of(asked(Interruption.TOOL_APPROVAL, top, "c2")));
        lifecycle.onEvent(SessionEvent.of(top, Optional.of(TurnId.of("t1")), Optional.empty(), new SessionStreamEvent.ApprovalResolved(
                "c1", top.value(), "t1", SessionStreamEvent.ApprovalResolved.Resolution.APPROVED)));
        assertThat(kept(sessions, top)).isEqualTo("NEEDS_APPROVAL");

        open.remove(top);
        running.put(top, TurnStatus.RUNNING);
        lifecycle.onEvent(SessionEvent.of(top, Optional.of(TurnId.of("t1")), Optional.empty(), new SessionStreamEvent.ApprovalResolved(
                "c2", top.value(), "t1", SessionStreamEvent.ApprovalResolved.Resolution.APPROVED)));
        assertThat(kept(sessions, top)).isEqualTo("BUSY");

        // The approval time limit rejected one asked again, and the turn ended meanwhile.
        open.put(top, List.of(asked(Interruption.TOOL_APPROVAL, top, "c3")));
        lifecycle.onEvent(SessionEvent.of(top, Optional.of(TurnId.of("t1")), Optional.empty(), new SessionStreamEvent.Waiting()));
        open.remove(top);
        running.remove(top);
        lifecycle.onEvent(SessionEvent.of(top, Optional.of(TurnId.of("t1")), Optional.empty(), new SessionStreamEvent.ApprovalResolved(
                "c3", top.value(), "t1", SessionStreamEvent.ApprovalResolved.Resolution.TIMED_OUT)));
        assertThat(kept(sessions, top)).isNull();

        for (int i = 0; i < 200 && told.size() < 4; i++) {
            Thread.sleep(10);
        }
        assertThat(told).containsExactly(
                new SessionLifecycleEvent.StatusChanged(top, ManagedSession.Status.NEEDS_APPROVAL),
                new SessionLifecycleEvent.StatusChanged(top, ManagedSession.Status.BUSY),
                new SessionLifecycleEvent.StatusChanged(top, ManagedSession.Status.NEEDS_APPROVAL),
                new SessionLifecycleEvent.StatusChanged(top, ManagedSession.Status.IDLE));
    }

    @Test
    void a_question_to_the_user_needs_input_until_it_is_answered() {
        SessionId top = open("top", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        running.put(top, TurnStatus.INTERRUPTED);
        open.put(top, List.of(asked(Interruption.USER_INPUT, top, "c1")));
        lifecycle.onEvent(SessionEvent.of(top, Optional.of(TurnId.of("t1")), Optional.empty(), new SessionStreamEvent.Waiting()));
        assertThat(watched.list(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(ManagedSession.Status.NEEDS_INPUT);

        open.remove(top);
        running.put(top, TurnStatus.RUNNING);
        lifecycle.onEvent(SessionEvent.of(top, Optional.of(TurnId.of("t1")), Optional.empty(), new SessionStreamEvent.Resumed()));
        assertThat(watched.list(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(ManagedSession.Status.BUSY);
    }

    @Test
    void a_list_shows_the_kept_status_and_reading_the_session_puts_a_stale_one_right() {
        SessionId top = open("top", "ada", null, "2026-11-01T00:00:00Z",
                Map.of(ManagedSession.STATUS, "NEEDS_APPROVAL")).id();

        // Kept before a crash: nothing waits any more, but a list does not ask.
        assertThat(watched.list(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(ManagedSession.Status.NEEDS_APPROVAL);
        assertThat(watched.find(top).orElseThrow().status()).isEqualTo(ManagedSession.Status.IDLE);
        assertThat(kept(sessions, top)).isNull();
        assertThat(watched.list(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(ManagedSession.Status.IDLE);
    }

    @Test
    void a_user_hears_what_changes_about_their_sessions_and_nobody_elses() throws InterruptedException {
        SessionManagement telling = watched;
        List<SessionLifecycleEvent> ada = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<SessionLifecycleEvent> bob = new java.util.concurrent.CopyOnWriteArrayList<>();
        telling.subscribe(ADA, ada::add);
        telling.subscribe(UserId.of("bob"), bob::add);

        SessionId id = telling.open(SessionSpec.of(ADA, HELPER)).id();
        SessionId below = open("below", "ada", id.value(), "2026-11-01T00:00:00Z", Map.of()).id();
        telling.rename(id, "Owls");
        // What a turn does reaches the list as the status of the session the user sees.
        running.put(id, TurnStatus.RUNNING);
        lifecycle.onEvent(SessionEvent.of(id, Optional.of(TurnId.of("t1")), Optional.empty(),
                new TurnStreamEvent.AskingLlm()));
        lifecycle.onEvent(SessionEvent.of(id, Optional.of(TurnId.of("t1")), Optional.empty(), new TurnStreamEvent.TextDelta("x")));
        open.put(id, List.of(asked(Interruption.TOOL_APPROVAL, below, "c1")));
        lifecycle.onEvent(SessionEvent.of(below, Optional.of(TurnId.of("t2")), Optional.of(TurnId.of("t1")),
                new SessionStreamEvent.Waiting()));
        open.remove(id);
        lifecycle.onEvent(SessionEvent.of(id, Optional.of(TurnId.of("t1")), Optional.empty(), new SessionStreamEvent.Resumed()));
        // The model being asked again says nothing new: the session is busy already.
        lifecycle.onEvent(SessionEvent.of(id, Optional.of(TurnId.of("t1")), Optional.empty(), new TurnStreamEvent.AskingLlm()));
        lifecycle.onEvent(SessionEvent.of(below, Optional.of(TurnId.of("t2")), Optional.of(TurnId.of("t1")),
                new SessionStreamEvent.Done(TurnStatus.COMPLETED, "", Optional.empty())));
        running.remove(id);
        lifecycle.onEvent(SessionEvent.of(id, Optional.of(TurnId.of("t1")), Optional.empty(),
                new SessionStreamEvent.Done(TurnStatus.COMPLETED, "Done.", Optional.empty())));
        lifecycle.onEvent(new SessionEvent("session.title", id, Optional.empty(), Optional.empty(), Map.of("title", "Owls at night")));
        telling.delete(id);

        for (int i = 0; i < 200 && ada.size() < 8; i++) {
            Thread.sleep(10);
        }
        assertThat(ada).containsExactly(
                new SessionLifecycleEvent.Opened(id, null, ManagedSession.CHAT),
                new SessionLifecycleEvent.Renamed(id, "Owls"),
                new SessionLifecycleEvent.StatusChanged(id, ManagedSession.Status.BUSY),
                new SessionLifecycleEvent.StatusChanged(id, ManagedSession.Status.NEEDS_APPROVAL),
                new SessionLifecycleEvent.StatusChanged(id, ManagedSession.Status.BUSY),
                new SessionLifecycleEvent.StatusChanged(id, ManagedSession.Status.IDLE),
                new SessionLifecycleEvent.Renamed(id, "Owls at night"),
                new SessionLifecycleEvent.Deleted(id));
        assertThat(bob).isEmpty();
    }
}
