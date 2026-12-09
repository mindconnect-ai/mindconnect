package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;

/**
 * The todo list and the memory are installed with a management runtime, and so are their tools: an
 * agent that names them is offered them. The built-in tools' own registry, which has neither service,
 * leaves them out without an error.
 */
@Timeout(30)
class InstallationToolsTest {

    @TempDir
    Path data;

    @Test
    void an_agent_that_names_the_todo_and_memory_tools_is_offered_them() {
        ScriptedModel model = new ScriptedModel().alwaysAnswer("Answered.");
        AgentDefinition planner = AgentDefinition.of("planner", "any")
                .withDescription("Plans.")
                .withInstructions("You plan.")
                .withTools(List.of("todo_write", "todo_read", "memory_write", "memory_read", "memory_delete"));
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data).build()) {
            Session session = runtime.get(SessionRuntime.class).sessionService().open(SessionSpec.of(UserId.of("ada"), planner));

            runtime.get(SessionRuntime.class).turnService().ask(session.id(), "Plan my day.");

            assertThat(model.requests().getFirst().tools()).extracting(ToolDefinition::name)
                    .contains("todo_write", "todo_read", "memory_write", "memory_read", "memory_delete");
        }
    }
}
