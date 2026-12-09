package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.AnsweredInterruption;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * {@link SessionHook#INTERRUPTION_ANSWER} is told once for the answer that counts, after it is
 * written onto the question — somebody's or the time limit's — and never for one not delivered.
 */
@Timeout(30)
class InterruptionAnswerHookTest {

    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("operator")
            .description("Runs commands.")
            .instructions("You operate.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("bash")))
            .maxRounds(5)
            .build();
    private static final UserId ADA = UserId.of("ada");
    private static final Duration LONG_ENOUGH = Duration.ofSeconds(10);

    private final ScriptedModel model = new ScriptedModel();
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final List<AnsweredInterruption> heard = new CopyOnWriteArrayList<>();
    private final List<TurnMessage> questions = new CopyOnWriteArrayList<>();
    private SessionRuntime runtime;

    private Session open(Duration approvalTimeLimit) {
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(Scope.of(Namespace.DEFAULT, ADA)));
        runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, approvalTimeLimit)
                .plugin(Plugin.of("audit", into -> into.listen(SessionHook.INTERRUPTION_ANSWER, (answered, question) -> {
                    heard.add(answered);
                    questions.add(question);
                })))
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        return runtime.sessionService().open(SessionSpec.of(AGENT));
    }

    @AfterEach
    void close() {
        if (runtime != null) {
            runtime.close();
        }
    }

    private TurnService turns() {
        return runtime.turnService();
    }

    /** A turn whose one call of bash asks, and has asked by the time this returns. */
    private TurnId asking(Session session) {
        model.callTool("c1", "bash", Map.of("command", "ls")).answer("Done.");
        TurnId turnId = turns().submit(TurnRequest.text(session.id(), "List it."), TurnListener.NOBODY);
        assertThat(turns().awaitStandstill(turnId, LONG_ENOUGH).waitsForAnswer()).isTrue();
        return turnId;
    }

    @Test
    void an_approval_is_told_once_with_the_call_the_answer_and_who_gave_it() {
        Session session = open(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        TurnId turnId = asking(session);
        Instant before = Instant.now();

        turns().submitResume(session.id(), List.of(InterruptionAnswer.approve("c1")));

        assertThat(turns().awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(heard).singleElement().satisfies(answered -> {
            assertThat(answered.context().session().id()).isEqualTo(session.id());
            assertThat(answered.context().turnId()).isEqualTo(turnId);
            assertThat(answered.interruption().kind()).isEqualTo(Interruption.TOOL_APPROVAL);
            assertThat(answered.interruption().call().toolName()).isEqualTo("bash");
            assertThat(answered.interruption().runsWith()).isEqualTo(Map.of("command", "ls"));
            assertThat(answered.answer()).isEqualTo(InterruptionAnswer.approve("c1"));
            assertThat(answered.answeredBy()).contains(ADA);
            assertThat(answered.timedOut()).isFalse();
            assertThat(answered.answeredAt()).isAfterOrEqualTo(before.minusMillis(1));
        });
        assertThat(questions).singleElement().satisfies(question ->
                assertThat(question.interruptionAnswer()).contains(InterruptionAnswer.approve("c1")));
    }

    @Test
    void a_rejection_is_told_once_with_its_reason_and_a_later_answer_is_not_told() {
        Session session = open(PermissionPlugin.NO_APPROVAL_TIME_LIMIT);
        TurnId turnId = asking(session);

        turns().submitResume(turnId, List.of(InterruptionAnswer.reject("c1", "keep it")));
        AnswerDelivery second = turns().submitResume(session.id(), List.of(InterruptionAnswer.approve("c1")));

        assertThat(second.turns()).isEmpty();
        assertThat(turns().awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(heard).singleElement().satisfies(answered -> {
            assertThat(answered.answer().approved()).isFalse();
            assertThat(answered.answer().text()).contains("keep it");
            assertThat(answered.answeredBy()).contains(ADA);
            assertThat(answered.timedOut()).isFalse();
        });
    }

    @Test
    void the_time_limits_rejection_is_told_as_the_time_limits() throws InterruptedException {
        Session session = open(Duration.ZERO);
        model.callTool("c1", "bash", Map.of("command", "ls")).answer("Done.");

        turns().submit(TurnRequest.text(session.id(), "List it."), TurnListener.NOBODY);

        // The time limit is a task of its own, which may run after the turn has come to stand still.
        Instant deadline = Instant.now().plus(LONG_ENOUGH);
        while (heard.isEmpty() && Instant.now().isBefore(deadline)) {
            Thread.sleep(10);
        }
        assertThat(turns().awaitIdle(session.id(), LONG_ENOUGH)).isEqualTo(SessionStatus.IDLE);
        assertThat(heard).singleElement().satisfies(answered -> {
            assertThat(answered.answer().approved()).isFalse();
            assertThat(answered.timedOut()).isTrue();
            assertThat(answered.answeredBy()).as("the time limit, not the user of the scope").isEmpty();
        });
    }
}
