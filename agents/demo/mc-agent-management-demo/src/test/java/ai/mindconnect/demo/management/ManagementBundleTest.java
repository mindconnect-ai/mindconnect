package ai.mindconnect.demo.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * The class path of mc-agent-management-bundle, this demo's only mindconnect dependency, builds a
 * management runtime on files: an agent stored in a namespace, a session opened on it and listed.
 * Nothing asks the model. A module the bundle stops bringing fails here rather than in a program
 * at start.
 */
class ManagementBundleTest {

    @TempDir
    Path data;

    @Test
    void a_management_runtime_on_files_stores_an_agent_in_a_namespace_and_opens_a_session_on_it() {
        UserId anna = UserId.of("anna");
        Scope acme = Scope.of(new Namespace("acme"), anna);

        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey("not-used"))
                .dataDirectory(data)
                .build()) {
            runtime.namespaceService().create("acme", "Acme", anna);
            ManagementRuntime inAcme = runtime.in(acme);
            inAcme.agentManagement().create(ManagedAgent.of(AgentDefinition.of("assistant", "any")
                    .withDescription("Answers for Acme.")
                    .withInstructions("You work for Acme.")));
            AgentDefinition assistant = inAcme.agentManagement().findAgentByName("assistant").orElseThrow().definition();
            inAcme.openSession(SessionSpec.of(anna, assistant));

            assertThat(inAcme.sessionManagement().getSessions(anna)).hasSize(1);
        }
    }
}
