package ai.mindconnect.agent.management;

import ai.mindconnect.agent.loop.domain.TurnId;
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
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.in.TurnListener;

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
    private final SessionManagement management = management(SessionDirectoryPolicy.unrestricted(),
            lifecycle(List.of(cleanedUp::add), request -> { throw new UnsupportedOperationException("no turns here"); }));

    /** A lifecycle over a turn service in which nothing goes on. */
    private SessionLifecycle lifecycle(List<SessionCleanup> cleanups,
                                       java.util.function.Function<TurnRequest, TurnId> submit) {
        return LifecyclePublisher.lifecycle(sessions, session -> Optional.empty(), session -> SessionStatus.IDLE, submit,
                cleanups);
    }

    private SessionManagement management(SessionDirectoryPolicy policy, SessionLifecycle lifecycle) {
        return new RepositorySessionManagement(sessions, runtime, agents, policy, lifecycle);
    }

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
    void a_session_shows_what_its_metadata_holds_and_what_it_lacks_reads_as_a_plain_chat() {
        open("plain", "ada", null, "2026-11-01T00:00:00Z", Map.of());
        open("set-up", "ada", null, "2026-11-02T00:00:00Z", Map.of(
                ManagedSession.TITLE, "Owls", ManagedSession.TYPE, "research",
                Session.WORKING_DIRECTORY, "/srv/owls",
                Session.ADDITIONAL_DIRECTORIES, List.of("/srv/shared")));

        assertThat(management.getSession(SessionId.of("plain"))).isEqualTo(new ManagedSession(SessionId.of("plain"), ADA,
                Optional.empty(), Optional.of(new SessionAgent(HELPER, false, Optional.empty())), Optional.empty(), ManagedSession.CHAT, SessionStatus.IDLE, SessionDirectories.NONE,
                Instant.parse("2026-11-01T00:00:00Z"), Map.of()));
        assertThat(management.getSession(SessionId.of("set-up"))).isEqualTo(new ManagedSession(SessionId.of("set-up"), ADA,
                Optional.empty(), Optional.of(new SessionAgent(HELPER, false, Optional.empty())), Optional.of("Owls"), "research", SessionStatus.IDLE,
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
        assertThat(changed.agent()).contains(new SessionAgent(other, false, Optional.empty()));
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
    void a_session_keeps_the_definition_of_its_stored_agent_and_tells_when_the_agent_changed() {
        RepositoryAgentManagement agentManagement = new RepositoryAgentManagement(agents);
        ManagedAgent owl = agentManagement.create(ManagedAgent.of(new AgentDefinition("owl", "Owls.",
                "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));
        SessionId id = management.openOn(ADA, owl.id()).id();
        assertThat(management.getSession(id).agent())
                .contains(new SessionAgent(owl.definition(), false, Optional.empty()));

        // The agent's group, icon and status are not what the session runs on.
        agentManagement.update(owl.id(), owl.version(), agent -> agent.shownAs(Optional.of("birds"),
                Optional.of("feather"), Optional.empty()));
        assertThat(management.getSession(id).agent().orElseThrow().outdated()).isEmpty();

        ManagedAgent edited = agentManagement.update(owl.id(), owl.version() + 1, agent -> agent.withDefinition(
                agent.definition().withInstructions("You know barn owls.")));

        assertThat(management.agentOf(id)).as("the definition the session began with").contains(owl.definition());
        assertThat(management.getSession(id).agent())
                .contains(new SessionAgent(owl.definition(), false, Optional.of(SessionAgent.Outdated.AGENT_CHANGED)));
        // Taken up again, the session runs on the agent as it is now and is not outdated any more.
        assertThat(management.useAgent(id, owl.id()).agent())
                .contains(new SessionAgent(edited.definition(), false, Optional.empty()));
        assertThatThrownBy(() -> management.useAgent(id, AgentId.of("no-such-agent")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_session_that_changed_its_copy_is_changed_in_the_session_and_not_outdated() {
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));
        SessionId id = management.openOn(ADA, owl.id()).id();
        AgentDefinition changed = owl.definition().withModel("gpt-other");

        ManagedSession after = management.changeAgent(id, changed);

        assertThat(after.agent()).contains(new SessionAgent(changed, true, Optional.empty()));
        assertThat(after.agentId()).as("where the copy came from").contains(owl.id());
        assertThat(management.agentOf(id)).contains(changed);
        // Changed back, the copy is what the session began with.
        assertThat(management.changeAgent(id, owl.definition()).agent().orElseThrow().changedInSession()).isFalse();
        // A session on a definition of its own is marked with that one.
        ManagedSession ofItsOwn = management.open(SessionSpec.of(ADA, HELPER));
        assertThat(ofItsOwn.agent()).contains(new SessionAgent(HELPER, false, Optional.empty()));
        assertThat(management.changeAgent(ofItsOwn.id(), HELPER.withInstructions("Help more.")).agent()
                .orElseThrow().changedInSession()).isTrue();
    }

    @Test
    void a_session_whose_agent_was_deleted_says_so_and_keeps_running_on_its_copy() {
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));
        SessionId id = management.openOn(ADA, owl.id()).id();

        agents.delete(owl.id());

        assertThat(management.getSession(id).agent())
                .contains(new SessionAgent(owl.definition(), false, Optional.of(SessionAgent.Outdated.AGENT_DELETED)));
        assertThat(management.list(ADA)).singleElement().extracting(session -> session.agent().orElseThrow().outdated())
                .isEqualTo(Optional.of(SessionAgent.Outdated.AGENT_DELETED));
        assertThat(management.agentOf(id)).contains(owl.definition());
    }

    @Test
    void a_session_stored_when_it_followed_its_agent_takes_the_agent_as_it_is_then_once() {
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));
        AgentDefinition edited = owl.definition().withInstructions("You know barn owls.");
        agents.update(owl.id(), agent -> agent.withDefinition(edited));
        // As such a session was kept: the definition of its last turn, and the reference.
        open("old", "ada", null, "2026-11-01T00:00:00Z", Map.of(ManagedSession.AGENT_ID, owl.id().value(),
                ManagedSession.AGENT, ManagedSession.REF));

        assertThat(management.list(ADA)).singleElement().extracting(ManagedSession::agent)
                .isEqualTo(Optional.of(new SessionAgent(edited, false, Optional.empty())));
        assertThat(management.getSession(SessionId.of("old")).agent())
                .contains(new SessionAgent(edited, false, Optional.empty()));
        Session kept = runtime.find(SessionId.of("old")).orElseThrow();
        assertThat(kept.agent()).isEqualTo(edited);
        assertThat(kept.metadata()).doesNotContainKey(ManagedSession.AGENT).containsKey(ManagedSession.AGENT_DIGEST);

        agents.update(owl.id(), agent -> agent.withDefinition(edited.withInstructions("You know eagle owls.")));
        assertThat(management.agentOf(SessionId.of("old"))).as("pinned from then on").contains(edited);
        assertThat(management.getSession(SessionId.of("old")).agent().orElseThrow().outdated())
                .contains(SessionAgent.Outdated.AGENT_CHANGED);
    }

    @Test
    void a_session_stored_when_it_followed_an_agent_that_is_gone_opens_and_says_so() {
        open("old", "ada", null, "2026-11-01T00:00:00Z", Map.of(ManagedSession.AGENT_ID, "gone",
                ManagedSession.AGENT, ManagedSession.REF));

        assertThat(management.getSession(SessionId.of("old")).agent())
                .contains(new SessionAgent(HELPER, false, Optional.of(SessionAgent.Outdated.AGENT_DELETED)));
        assertThat(management.agentOf(SessionId.of("old"))).contains(HELPER);
    }

    @Test
    void a_turn_is_submitted_on_the_definition_the_session_keeps() {
        RepositoryAgentManagement agentManagement = new RepositoryAgentManagement(agents);
        ManagedAgent owl = agentManagement.create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));
        List<TurnRequest> submitted = new java.util.ArrayList<>();
        SessionManagement submitting = management(SessionDirectoryPolicy.unrestricted(),
                lifecycle(List.of(), request -> {
                    submitted.add(request);
                    return TurnId.of("t1");
                }));
        SessionId id = submitting.open(submitting.specOn(ADA, owl.id())).id();
        agentManagement.update(owl.id(), owl.version(), agent -> agent.withDefinition(
                agent.definition().withInstructions("You know barn owls.")));

        TurnRequest request = TurnRequest.text(id, "Hoo?");
        assertThat(submitting.submit(request, TurnListener.NOBODY)).isEqualTo(TurnId.of("t1"));

        assertThat(submitted).containsExactly(request);
        assertThat(runtime.find(id).orElseThrow().agent()).isEqualTo(owl.definition());
        assertThatThrownBy(() -> submitting.submit(TurnRequest.text(SessionId.of("gone"), "?"), TurnListener.NOBODY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_session_opened_on_a_stored_agent_runs_on_its_definition() {
        ManagedAgent owl = new RepositoryAgentManagement(agents).create(ManagedAgent.of(new AgentDefinition("owl",
                "Owls.", "You know owls.", ModelSettings.NONE, List.of(), 5, Map.of())));

        ManagedSession opened = management.openOn(ADA, owl.id());

        assertThat(opened.userId()).isEqualTo(ADA);
        assertThat(opened.agentId()).contains(owl.id());
        assertThat(opened.agent()).contains(new SessionAgent(owl.definition(), false, Optional.empty()));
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
        SessionManagement placing = management(homes,
                lifecycle(List.of(cleanedUp::add), request -> { throw new UnsupportedOperationException("no turns here"); }));

        ManagedSession referring = placing.open(placing.specOn(ADA, owl.id()));
        assertThat(referring.agent()).contains(new SessionAgent(owl.definition(), false, Optional.empty()));
        assertThat(referring.type()).isEqualTo(ManagedSession.CHAT);
        assertThat(referring.directories().workingDirectory()).contains(Path.of("/home/ada/" + referring.id().value()));
        // The runtime finds it, with the agent's definition to run on.
        assertThat(runtime.find(referring.id()).orElseThrow().agent()).isEqualTo(owl.definition());
        // Kept with the stored agent it came from and the mark of that agent as it was.
        assertThat(runtime.find(referring.id()).orElseThrow().metadata())
                .containsEntry("agentId", owl.id().value()).containsKey("agentDigest").doesNotContainKey("agent");
        assertThat(placing.list(ADA)).extracting(ManagedSession::id).containsExactly(referring.id());

        ManagedSession ofItsOwn = placing.open(SessionSpec.of(ADA, HELPER)
                .withMetadata(ManagedSession.TYPE, "research").withDirectories(new SessionDirectories(Optional.of(Path.of("/srv/owls")), List.of(Path.of("/srv/mice")))));
        assertThat(ofItsOwn.agent()).contains(new SessionAgent(HELPER, false, Optional.empty()));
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
        SessionManagement guarded = management(underSrv,
                lifecycle(List.of(cleanedUp::add), request -> { throw new UnsupportedOperationException("no turns here"); }));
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

        List<ManagedMessage> said = management.getMessages(id);
        assertThat(said).extracting(ManagedMessage::sequence).containsExactly(1L, 2L, 3L, 4L);
        assertThat(said).extracting(message -> message.message().text())
                .containsExactly("First question", "First answer", "Second question", "Second answer");
        assertThat(said).allSatisfy(message -> assertThat(message.sentAt()).isNotNull());

        management.deleteFrom(id, 3);

        assertThat(runtime.messages(id)).extracting(TurnMessage::text).containsExactly("First question", "First answer");
    }

    @Test
    void what_a_turn_that_has_not_ended_wrote_is_not_deleted_from_under_it() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        TurnId asking = TurnId.of("t2");
        runtime.append(id, List.of(
                TurnMessage.user("First question").inTurn(TurnId.of("t1")),
                TurnMessage.assistant("First answer").inTurn(TurnId.of("t1")),
                TurnMessage.user("Second question").inTurn(asking),
                TurnMessage.interruption("c1", "bash", "tool_approval", Map.of()).inTurn(asking)));
        java.util.concurrent.atomic.AtomicReference<Optional<ai.mindconnect.agent.session.domain.Turn>> unfinished =
                new java.util.concurrent.atomic.AtomicReference<>(Optional.of(new ai.mindconnect.agent.session.domain.Turn(
                        asking, Optional.empty(), id, HELPER, ai.mindconnect.agent.session.domain.TurnStatus.INTERRUPTED,
                        List.of(), Optional.empty(), Optional.empty())));
        SessionManagement whileAsking = management(SessionDirectoryPolicy.unrestricted(), LifecyclePublisher.lifecycle(
                sessions, session -> unfinished.get(), session -> SessionStatus.NEEDS_APPROVAL,
                request -> { throw new UnsupportedOperationException("no turns here"); }, List.of()));

        assertThatThrownBy(() -> whileAsking.deleteFrom(id, 3)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("t2");
        assertThatThrownBy(() -> whileAsking.deleteRange(id, 1, 4)).isInstanceOf(IllegalStateException.class);
        assertThat(runtime.messages(id)).hasSize(4);

        // What an earlier turn wrote is nobody's any more, and once the turn has ended so is what it wrote.
        assertThat(whileAsking.deleteRange(id, 1, 2)).isEqualTo(2);
        unfinished.set(Optional.empty());
        assertThat(whileAsking.deleteFrom(id, 3)).isEqualTo(2);
    }

    @Test
    void messages_are_deleted_from_one_named_by_its_id_and_an_unknown_id_is_refused() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        runtime.append(id, List.of(TurnMessage.assistant("one"), TurnMessage.assistant("two"),
                TurnMessage.assistant("three")));
        String second = management.getMessages(id).get(1).id();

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
        long second = management.getMessages(id).get(1).sequence();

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
        assertThatThrownBy(() -> management.getSession(child)).isInstanceOf(IllegalArgumentException.class);
        // Whoever keeps something per session hears of each one that went, the one under it first.
        assertThat(cleanedUp).extracting(session -> session.id().value()).containsExactly("child", "top");
        assertThat(messages.findBySession(child)).isEmpty();
        assertThat(runtime.messages(other)).hasSize(1);
    }

    /** Where a session's tree stands, per session, as the turn service would read it: idle where it says nothing. */
    private final Map<SessionId, SessionStatus> read = new java.util.concurrent.ConcurrentHashMap<>();
    private final SessionLifecycle lifecycle = LifecyclePublisher.lifecycle(sessions, session -> Optional.empty(),
            session -> read.getOrDefault(session, SessionStatus.IDLE),
            request -> { throw new UnsupportedOperationException("no turns here"); }, List.of());
    private final SessionManagement watched = management(SessionDirectoryPolicy.unrestricted(), lifecycle);

    private static Object kept(SessionRepository sessions, SessionId id) {
        return sessions.find(id).orElseThrow().metadata().get(ManagedSession.STATUS);
    }

    @Test
    void a_session_read_alone_shows_the_status_the_turn_service_reads_for_its_tree() {
        SessionId id = open("s1", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        SessionId below = open("below", "ada", "s1", "2026-11-01T00:01:00Z", Map.of()).id();

        assertThat(watched.getSession(id).status()).isEqualTo(SessionStatus.IDLE);
        for (SessionStatus status : SessionStatus.values()) {
            read.put(id, status);
            assertThat(watched.getSession(id).status()).isEqualTo(status);
        }
        // A session beneath another is read anew wherever it is shown, and keeps nothing.
        read.put(below, SessionStatus.NEEDS_INPUT);
        assertThat(watched.children(id)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(SessionStatus.NEEDS_INPUT);
        assertThat(watched.getSession(below).status()).isEqualTo(SessionStatus.NEEDS_INPUT);
        assertThat(kept(sessions, below)).isNull();
    }

    @Test
    void a_status_told_for_the_session_at_the_top_is_kept_by_its_name_and_shown_in_the_list_and_idle_keeps_none()
            throws InterruptedException {
        SessionId top = open("top", "ada", null, "2026-11-01T00:00:00Z", Map.of()).id();
        open("below", "ada", "top", "2026-11-01T00:01:00Z", Map.of());
        List<SessionLifecycleEvent> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        watched.listen(ADA, told::add);

        for (SessionStatus status : List.of(SessionStatus.NEEDS_APPROVAL, SessionStatus.BUSY, SessionStatus.NEEDS_INPUT)) {
            lifecycle.session(new SessionLifecycleEvent.StatusChanged(top, status));

            assertThat(kept(sessions, top)).isEqualTo(status.name());
            assertThat(watched.list(ADA)).singleElement().extracting(ManagedSession::status).isEqualTo(status);
        }
        // Told again what is kept already: nothing changes, and the user is not told twice.
        lifecycle.session(new SessionLifecycleEvent.StatusChanged(top, SessionStatus.NEEDS_INPUT));
        lifecycle.session(new SessionLifecycleEvent.StatusChanged(top, SessionStatus.IDLE));
        assertThat(sessions.find(top).orElseThrow().metadata()).doesNotContainKey(ManagedSession.STATUS);
        assertThat(kept(sessions, SessionId.of("below"))).isNull();

        for (int i = 0; i < 200 && told.size() < 4; i++) {
            Thread.sleep(10);
        }
        assertThat(told).containsExactly(
                new SessionLifecycleEvent.StatusChanged(top, SessionStatus.NEEDS_APPROVAL),
                new SessionLifecycleEvent.StatusChanged(top, SessionStatus.BUSY),
                new SessionLifecycleEvent.StatusChanged(top, SessionStatus.NEEDS_INPUT),
                new SessionLifecycleEvent.StatusChanged(top, SessionStatus.IDLE));
    }

    @Test
    void a_list_shows_the_kept_status_and_reading_the_session_puts_a_stale_one_right() {
        SessionId top = open("top", "ada", null, "2026-11-01T00:00:00Z",
                Map.of(ManagedSession.STATUS, "NEEDS_APPROVAL")).id();

        // Kept before a crash: nothing waits any more, but a list does not ask.
        assertThat(watched.list(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(SessionStatus.NEEDS_APPROVAL);
        assertThat(watched.getSession(top).status()).isEqualTo(SessionStatus.IDLE);
        assertThat(kept(sessions, top)).isNull();
        assertThat(watched.list(ADA)).singleElement()
                .extracting(ManagedSession::status).isEqualTo(SessionStatus.IDLE);
    }

    @Test
    void a_user_hears_what_changes_about_their_sessions_and_nobody_elses() throws InterruptedException {
        SessionManagement telling = watched;
        List<SessionLifecycleEvent> ada = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<SessionLifecycleEvent> bob = new java.util.concurrent.CopyOnWriteArrayList<>();
        telling.listen(ADA, ada::add);
        telling.listen(UserId.of("bob"), bob::add);

        SessionId id = telling.open(SessionSpec.of(ADA, HELPER)).id();
        Session opened = sessions.find(id).orElseThrow();
        // A session under another one is in no list of the user's: nothing of it is told.
        SessionId below = telling.open(SessionSpec.of(ADA, HELPER).childOf(id)).id();
        telling.rename(below, "Mice");
        telling.rename(id, "Owls");
        // What the turns of its tree do reaches the list as the status the runtime tells for the session at the top.
        lifecycle.session(new SessionLifecycleEvent.StatusChanged(id, SessionStatus.BUSY));
        lifecycle.session(new SessionLifecycleEvent.StatusChanged(id, SessionStatus.NEEDS_APPROVAL));
        lifecycle.session(new SessionLifecycleEvent.StatusChanged(id, SessionStatus.BUSY));
        lifecycle.session(new SessionLifecycleEvent.StatusChanged(id, SessionStatus.IDLE));
        // A title was found for it: the runtime's title plugin says so.
        lifecycle.session(new SessionLifecycleEvent.Renamed(id, "Owls at night"));
        telling.delete(id);

        for (int i = 0; i < 200 && ada.size() < 8; i++) {
            Thread.sleep(10);
        }
        assertThat(opened.metadata()).containsEntry(ManagedSession.TYPE, ManagedSession.CHAT);
        assertThat(ada).containsExactly(
                new SessionLifecycleEvent.Opened(opened),
                new SessionLifecycleEvent.Renamed(id, "Owls"),
                new SessionLifecycleEvent.StatusChanged(id, SessionStatus.BUSY),
                new SessionLifecycleEvent.StatusChanged(id, SessionStatus.NEEDS_APPROVAL),
                new SessionLifecycleEvent.StatusChanged(id, SessionStatus.BUSY),
                new SessionLifecycleEvent.StatusChanged(id, SessionStatus.IDLE),
                new SessionLifecycleEvent.Renamed(id, "Owls at night"),
                new SessionLifecycleEvent.Deleted(id));
        assertThat(bob).isEmpty();
        assertThatThrownBy(() -> telling.getSession(id)).isInstanceOf(IllegalArgumentException.class);
    }
}
