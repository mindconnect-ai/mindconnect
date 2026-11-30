package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.namespace.plugin.NamespacePlugin;

/** An installation on files, put together by the builder alone, with a model the test speaks for. */
@Timeout(20)
class ManagementRuntimeBuilderTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "Helps.", "You help.");

    @TempDir
    Path data;

    private ManagementRuntime runtime() {
        return new ManagementRuntimeBuilder().modelGateway(new AnsweringModel()).dataDirectory(data).build();
    }

    @Test
    void a_built_runtime_answers_in_a_session() {
        try (ManagementRuntime runtime = runtime()) {
            Session session = runtime.sessionRuntime().openSession(ASSISTANT);

            assertThat(runtime.sessionRuntime().ask(session, "Hello?")).isEqualTo(AnsweringModel.ANSWER);
            assertThat(runtime.sessionManagement().find(session.id())).isPresent();
        }
    }

    @Test
    void an_agent_created_through_the_management_is_found_after_a_rebuild_on_the_same_data_directory() {
        ManagedAgent created;
        try (ManagementRuntime before = runtime()) {
            created = before.agentManagement().create(ManagedAgent.of(ASSISTANT));
            assertThat(before.agentManagement().findByName("assistant")).map(ManagedAgent::id).contains(created.id());
        }

        try (ManagementRuntime after = runtime()) {
            assertThat(after.agentManagement().find(created.id())).map(agent -> agent.definition().name()).contains("assistant");
        }
    }

    @Test
    void a_runtime_without_a_data_directory_is_refused() {
        assertThatThrownBy(() -> new ManagementRuntimeBuilder().modelGateway(new AnsweringModel()).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("dataDirectory");
    }

    /** A program started per command leaves the title out: its call in the background would be cut off at the end. */
    @Test
    void a_default_plugin_of_the_sessions_left_out_is_not_installed() throws InterruptedException {
        AtomicInteger titleCalls = new AtomicInteger();
        ModelGateway model = new ModelGateway() {
            @Override
            public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
                if (requestId.startsWith("session-title")) {
                    titleCalls.incrementAndGet();
                }
                return LlmAnswer.of(List.of(TurnMessage.assistant(AnsweringModel.ANSWER)), new Usage(10, 1));
            }

            @Override
            public void cancel(String requestId) {
            }
        };
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = runtime.sessionRuntime().openSession(ASSISTANT);
            assertThat(runtime.sessionRuntime().ask(session, "Hello?")).isEqualTo(AnsweringModel.ANSWER);
            Thread.sleep(300);

            assertThat(titleCalls).hasValue(0);
            assertThat(runtime.sessionManagement().find(session.id()).orElseThrow().title()).isNull();
        }
    }

    /** As a host does with its own users or namespaces: the kind is left out of the installation's, the host's own one stays. */
    @Test
    void a_plugin_of_a_kind_left_out_that_the_program_hands_over_is_installed() {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(new AnsweringModel())
                .dataDirectory(data).without(NamespacePlugin.class).plugin(new NamespacePlugin()).build()) {
            assertThat(runtime.namespaceService().all()).isNotNull();
        }
    }
}
