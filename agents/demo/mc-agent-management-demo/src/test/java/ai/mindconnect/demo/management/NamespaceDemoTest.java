package ai.mindconnect.demo.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;

/**
 * What {@link NamespaceDemo} claims, with a model the test speaks for: each namespace's {@code assistant}
 * answers with its own instructions, and anna's sessions are each in the namespace they were opened in.
 */
@Timeout(60)
class NamespaceDemoTest {

    @TempDir
    Path data;

    @Test
    void each_namespace_answers_with_its_own_agent_and_keeps_its_own_sessions() {
        ScriptedModel model = new ScriptedModel()
                .forAgent(NamespaceDemo.ACME_ASSISTANT.instructions(),
                        new ScriptedModel().answer("Acme, rocket skates."))
                .forAgent(NamespaceDemo.GLOBEX_ASSISTANT.instructions(),
                        new ScriptedModel().answer("Globex, doomsday devices."));

        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            assertThat(NamespaceDemo.run(runtime)).containsExactly(
                    "acme: Acme, rocket skates.",
                    "globex: Globex, doomsday devices.",
                    "anna's sessions in acme: 1",
                    "anna's sessions in globex: 1",
                    "anna's sessions in local: 0");
        }
    }
}
