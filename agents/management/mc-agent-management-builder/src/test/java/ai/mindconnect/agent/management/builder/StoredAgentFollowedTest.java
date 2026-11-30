package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.port.in.TurnService;

/**
 * A session opened on a stored agent runs every turn on that agent as it stands when the turn
 * begins — whether the turn is submitted to the turn service or started through the session runtime.
 */
@Timeout(30)
class StoredAgentFollowedTest {

    private static final UserId ADA = UserId.of("ada");

    @TempDir
    Path data;

    private final InstructionsModel model = new InstructionsModel();

    @Test
    void a_turn_submitted_to_the_turn_service_runs_on_the_stored_agent_as_last_edited() throws InterruptedException {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            ManagedAgent stored = runtime.agentManagement().create(ManagedAgent.of(
                    AgentDefinition.of("helper", "Helps.", "First instructions.")));
            ManagedSession session = runtime.sessionManagement().open(SessionSpec.of(ADA), stored.id());
            TurnService turns = runtime.sessionRuntime().turnService();

            awaitEnd(turns, turns.submit(TurnRequest.text(session.id(), "One.")));
            edit(runtime, stored, "Second instructions.");
            awaitEnd(turns, turns.submit(TurnRequest.text(session.id(), "Two.")));

            assertThat(model.instructions).hasSize(2);
            assertThat(model.instructions.get(0)).contains("First instructions.");
            assertThat(model.instructions.get(1)).contains("Second instructions.").doesNotContain("First instructions.");
        }
    }

    @Test
    void a_turn_started_through_the_session_runtime_runs_on_the_stored_agent_as_last_edited() {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            ManagedAgent stored = runtime.agentManagement().create(ManagedAgent.of(
                    AgentDefinition.of("helper", "Helps.", "First instructions.")));
            ManagedSession opened = runtime.sessionManagement().open(SessionSpec.of(ADA), stored.id());
            Session session = runtime.sessionRuntime().sessionService().find(opened.id()).orElseThrow();

            runtime.sessionRuntime().start(session, "One.");
            edit(runtime, stored, "Second instructions.");
            runtime.sessionRuntime().start(session, "Two.");

            assertThat(model.instructions).hasSize(2);
            assertThat(model.instructions.get(1)).contains("Second instructions.").doesNotContain("First instructions.");
        }
    }

    private static void edit(ManagementRuntime runtime, ManagedAgent stored, String instructions) {
        ManagedAgent current = runtime.agentManagement().find(stored.id()).orElseThrow();
        AgentDefinition definition = current.definition();
        runtime.agentManagement().update(stored.id(), current.version(), agent -> agent.withDefinition(
                new AgentDefinition(definition.name(), definition.description(), instructions,
                        definition.modelSettings(), definition.tools(), definition.maxRounds(), definition.metadata())));
    }

    private static void awaitEnd(TurnService turns, TurnId id) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!turns.find(id).orElseThrow().status().isFinal()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    /** Answers at once and keeps the instructions of every turn's model call. */
    private static final class InstructionsModel implements ModelGateway {
        private final List<String> instructions = new CopyOnWriteArrayList<>();

        @Override
        public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
            if (!requestId.startsWith("session-title")) {
                instructions.add(prompt.instructions());
            }
            return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), new Usage(1, 1));
        }

        @Override
        public void cancel(String requestId) {
        }
    }
}
