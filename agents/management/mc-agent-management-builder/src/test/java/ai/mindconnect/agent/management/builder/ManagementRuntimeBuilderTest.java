package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.domain.Session;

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
}
