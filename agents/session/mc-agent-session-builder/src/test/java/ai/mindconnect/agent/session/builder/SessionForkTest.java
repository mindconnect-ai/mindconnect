package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import java.time.Instant;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A program that lists a user's sessions and branches one off: a fork starts with what was said and
 * goes its own way, a fork as child stands under its source, and of a turn the source has not
 * finished it takes what is done, never what runs or asks.
 */
@Timeout(30)
class SessionForkTest {

    private static final UserId ADA = UserId.of("ada");
    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withToolBindings(List.of(ToolBinding.of("bash")))
            .withMaxRounds(10);

    private final ScriptedModel model = new ScriptedModel();
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
            .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
            .permissionRule(PermissionRule.ask("bash"))
            .without(SessionTitleGeneratorPlugin.class).build();
    private final SessionService sessionService = registry.get(SessionService.class);
    private final TurnService turnService = registry.get(TurnService.class);

    @TempDir
    Path directory;

    @AfterEach
    void close() {
        runtime.close();
    }

    private Session open(SessionRuntime runtime, Map<String, Object> metadata) {
        return runtime.sessionService().createSession(new SessionSpec(ADA, Optional.empty(), ASSISTANT, metadata, Optional.empty()));
    }

    /** Asks in the session with the answer given beforehand, and returns the user's messages the model read. */
    private List<String> asked(SessionRuntime runtime, Session session, String message, String answer)
            throws InterruptedException {
        model.answer(TurnMessage.assistant(answer));
        runtime.turnService().ask(session.id(), message);
        return model.nextRequest().userTexts();
    }

    private static List<String> texts(SessionRuntime runtime, Session session) {
        return runtime.sessionService().getMessages(session.id()).stream().map(TurnMessage::text).toList();
    }

    @Test
    void a_fork_knows_what_was_said_before_it_and_neither_hears_what_the_other_is_told_after()
            throws InterruptedException {
        Session original = open(runtime, Map.of(Session.WORKING_DIRECTORY, "/work/project",
                Session.SUB_AGENT_SESSION_NAMES, List.of("verifier-1")));
        asked(runtime, original, "List the vendors.", "A, B, C.");

        Session fork = runtime.sessionService().createSession(SessionSpec.forkOf(original));

        assertThat(asked(runtime, original, "Drop A.", "B, C.")).containsExactly("List the vendors.", "Drop A.");
        assertThat(asked(runtime, fork, "Drop C.", "A, B.")).containsExactly("List the vendors.", "Drop C.");
        assertThat(fork.id()).isNotEqualTo(original.id());
        assertThat(fork.userId()).isEqualTo(ADA);
        assertThat(fork.parentId()).isEmpty();
        assertThat(fork.agent()).isEqualTo(ASSISTANT);
        assertThat(fork.metadata()).containsEntry(Session.WORKING_DIRECTORY, "/work/project")
                .doesNotContainKey(Session.SUB_AGENT_SESSION_NAMES);
        assertThat(runtime.sessionService().findSession(original.id()).orElseThrow().metadata())
                .containsEntry(Session.SUB_AGENT_SESSION_NAMES, List.of("verifier-1"));
    }

    @Test
    void a_fork_as_child_stands_under_its_source_and_is_in_no_list_of_the_user() throws InterruptedException {
        Session original = open(runtime, Map.of());
        asked(runtime, original, "List the vendors.", "A, B, C.");

        Session child = runtime.sessionService().createSession(SessionSpec.forkOf(original).childOf(original.id()));

        assertThat(child.parentId()).contains(original.id());
        assertThat(child.userId()).isEqualTo(ADA);
        assertThat(texts(runtime, child)).containsExactly("List the vendors.", "A, B, C.");
        assertThat(sessionService.getSessions(ADA)).extracting(Session::id).containsExactly(original.id());
    }

    @Test
    void the_list_holds_the_users_sessions_and_their_forks_newest_first() throws InterruptedException {
        Session first = open(runtime, Map.of());
        Thread.sleep(5);
        Session second = open(runtime, Map.of());
        Thread.sleep(5);
        Session fork = runtime.sessionService().createSession(SessionSpec.forkOf(first));
        runtime.sessionService().createSession(SessionSpec.of(UserId.of("bob"), ASSISTANT));
        runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

        assertThat(sessionService.getSessions(ADA)).extracting(Session::id)
                .containsExactly(fork.id(), second.id(), first.id());
    }

    @Test
    void a_turn_that_has_not_ended_goes_along_as_far_as_it_got_and_runs_on_in_the_original_only()
            throws InterruptedException {
        Session original = open(runtime, Map.of());
        asked(runtime, original, "List the vendors.", "A, B, C.");
        Turn running = queued(original.id(), "Compare them.");
        model.nextRequest();

        Session fork = runtime.sessionService().createSession(SessionSpec.forkOf(original));

        assertThat(texts(runtime, fork)).containsExactly("List the vendors.", "A, B, C.", "Compare them.");
        assertThat(turnService.findUnfinishedTurn(fork.id())).isEmpty();
        model.answer(TurnMessage.assistant("B is cheapest."));
        assertThat(stood(running.id()).status()).isEqualTo(TurnStatus.COMPLETED);
        assertThat(texts(runtime, fork)).containsExactly("List the vendors.", "A, B, C.", "Compare them.");
        assertThat(asked(runtime, fork, "Drop C.", "A, B.")).containsExactly("List the vendors.", "Compare them.", "Drop C.");
    }

    @Test
    void an_approval_the_original_waits_for_stays_with_it() throws InterruptedException {
        Session original = open(runtime, Map.of());
        asked(runtime, original, "List the vendors.", "A, B, C.");
        model.answer(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        Turn waiting = runtime.turnService().run(TurnRequest.text(original.id(), "Clean up."));
        model.nextRequest();

        Session fork = runtime.sessionService().createSession(SessionSpec.forkOf(original));

        assertThat(texts(runtime, fork)).containsExactly("List the vendors.", "A, B, C.", "Clean up.");
        assertThat(turnService.getOpenInterruptions(fork.id())).isEmpty();
        assertThat(asked(runtime, fork, "Drop C.", "A, B.")).containsExactly("List the vendors.", "Clean up.", "Drop C.");
        model.answer(TurnMessage.assistant("Cleaned up."));
        Turn ended = runtime.turnService().resume(waiting.id(), List.of(InterruptionAnswer.approve(waiting.interruptions().getFirst().id())));
        assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
    }

    @Test
    void forking_a_session_that_does_not_exist_names_its_id() {
        Session gone = new Session(SessionId.of("no-such-session"), ADA, Optional.empty(), ASSISTANT, Map.of(),
                Instant.now());

        assertThatThrownBy(() -> runtime.sessionService().createSession(SessionSpec.forkOf(gone)))
                .isInstanceOf(NotFoundException.class).hasMessageContaining("no-such-session");
        assertThatThrownBy(() -> runtime.sessionService().createSession(SessionSpec.forkOf(gone).childOf(gone.id())))
                .isInstanceOf(NotFoundException.class).hasMessageContaining("no-such-session");
    }

    @Test
    void a_fork_on_files_is_listed_and_continued_by_the_next_runtime_over_the_same_directory()
            throws InterruptedException {
        Session original;
        Session fork;
        try (SessionRuntime before = onFiles(new DefaultPluginRegistry())) {
            original = open(before, Map.of());
            asked(before, original, "List the vendors.", "A, B, C.");
            fork = before.sessionService().createSession(SessionSpec.forkOf(original));
            before.sessionService().createSession(SessionSpec.of(ASSISTANT));
        }

        PluginRegistry restarted = new DefaultPluginRegistry();
        try (SessionRuntime after = onFiles(restarted)) {
            assertThat(restarted.get(SessionService.class).getSessions(ADA)).extracting(Session::id)
                    .containsExactly(fork.id(), original.id());
            assertThat(asked(after, after.sessionService().findSession(fork.id()).orElseThrow(), "Drop C.", "A, B."))
                    .containsExactly("List the vendors.", "Drop C.");
        }
    }

    private SessionRuntime onFiles(PluginRegistry registry) {
        return new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .plugin(new FileSessionRepositoryPlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, directory)
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    /** Queues the message as the session's next turn and returns it as it stands then. */
    private Turn queued(ai.mindconnect.agent.SessionId sessionId, String message) {
        return turnService.findTurn(turnService.submit(
                ai.mindconnect.agent.session.domain.TurnRequest.text(sessionId, message), TurnListener.NOBODY)).orElseThrow();
    }

    /** The turn at its standstill. */
    private Turn stood(ai.mindconnect.agent.loop.domain.TurnId turnId) {
        return turnService.awaitStandstill(turnId);
    }
}
