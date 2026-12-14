package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Every agent the app ships runs a turn on a fresh installation, as delivered and under the
 * {@code server} profile: a binding to a tool the installation switched off (bash there) or that
 * no source provides (web_search without a key, the tools of the seeded, disabled Gmail MCP server) must not fail it.
 */
@SpringBootTest(properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false"
})
@Import(ShippedAgentsRunATurnTest.ScriptedModel.class)
class ShippedAgentsRunATurnTest {

    private static final UserId USER = UserId.of("mc_user");

    /** Answers every request at once; keeps what it was asked. */
    static final class AnsweringModel implements ModelGateway {
        final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            prompts.add(prompt);
            return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    @TestConfiguration
    static class ScriptedModel {
        @Bean
        AnsweringModel answeringModel() {
            return new AnsweringModel();
        }

        /** After the starter's plugins: its model answers instead of a provider. */
        @Bean
        Plugin scriptedModelPlugin(AnsweringModel model) {
            return Plugin.of("scripted-model", registry -> registry.provide(ModelGateway.class, () -> model));
        }
    }

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-shipped-agents-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Nested
    @Timeout(60)
    class AsDelivered {
        @Autowired LocalManagementRuntime runtime;
        @Autowired ThreadBoundScopeSupplier scope;
        @Autowired AnsweringModel model;

        @Test
        void every_shipped_agent_runs_a_turn() throws Exception {
            assertThat(failedTurns(runtime.agentManagement(), runtime.sessionManagement(), runtime.turnService(),
                    scope, model)).isEmpty();
            assertThat(model.prompts).flatExtracting(LlmPrompt::tools).extracting(ToolDefinition::name)
                    .as("as delivered, bash is there").contains("bash");
        }
    }

    @Nested
    @Timeout(60)
    @ActiveProfiles("server")
    class UnderTheServerProfile {
        @Autowired LocalManagementRuntime runtime;
        @Autowired ThreadBoundScopeSupplier scope;
        @Autowired AnsweringModel model;

        @Test
        void every_shipped_agent_runs_a_turn_without_the_tools_the_profile_switches_off() throws Exception {
            assertThat(failedTurns(runtime.agentManagement(), runtime.sessionManagement(), runtime.turnService(),
                    scope, model)).isEmpty();
            assertThat(model.prompts).flatExtracting(LlmPrompt::tools).extracting(ToolDefinition::name)
                    .doesNotContain("bash");
        }
    }

    /** One turn of each shipped agent; the agents whose turn failed, with why. */
    private static Map<String, String> failedTurns(AgentManagement agents, SessionManagement sessions,
            TurnService turns, ThreadBoundScopeSupplier scope, AnsweringModel model) throws Exception {
        return scope.callIn(Scope.local(), () -> {
            // What a fresh installation holds: the seeds of every jar, without those of extensions it leaves off.
            List<ManagedAgent> shipped = agents.getAgents();
            assertThat(shipped).extracting(agent -> agent.definition().name())
                    .contains("default-chat", "coding-assistant", "research-lead", "url-reader", "Summarizer");
            Map<String, String> failed = new ConcurrentHashMap<>();
            for (ManagedAgent agent : shipped) {
                ManagedSession session = sessions.createSession(agent.sessionSpec(USER));
                Turn turn = ended(turns, turns.submit(TurnRequest.text(session.id(), "Hello."), TurnListener.NOBODY));
                turn.failure().ifPresent(failure -> failed.put(agent.definition().name(), failure.message()));
            }
            assertThat(model.prompts).as("the scripted model answered").isNotEmpty();
            return failed;
        });
    }

    private static Turn ended(TurnService turns, TurnId id) throws InterruptedException {
        while (!turns.findTurn(id).orElseThrow().status().isFinal()) {
            Thread.sleep(10);
        }
        return turns.findTurn(id).orElseThrow();
    }
}
