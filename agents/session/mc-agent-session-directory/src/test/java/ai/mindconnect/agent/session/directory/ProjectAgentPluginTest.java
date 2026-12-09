package ai.mindconnect.agent.session.directory;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** A project's agents are there for an agent working in the project, without the program naming them. */
class ProjectAgentPluginTest {

    /** Names no sub-agent. */
    private static final AgentDefinition CODER = AgentDefinition.builder()
            .name("coder")
            .description("Codes.")
            .instructions("You code.")
            .model("any")
            .build();

    @TempDir
    Path project;

    @Test
    void an_agent_that_names_no_sub_agent_is_offered_the_projects_agents() throws IOException {
        PluginRegistry registry = registry();
        registry.install(new ProjectAgentPlugin());
        Session session = sessionWithVerifier();

        List<ToolDefinition> offered = offered(registry, session);

        assertThat(offered).extracting(ToolDefinition::name).contains("run_agent", "send_to_agent");
        assertThat(offered).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .satisfies(tool -> assertThat(tool.description()).endsWith("Available to you: verifier."));
    }

    @Test
    void without_the_plugin_the_projects_agents_are_not_offered() throws IOException {
        Session session = sessionWithVerifier();

        assertThat(offered(registry(), session)).extracting(ToolDefinition::name)
                .doesNotContain("run_agent", "send_to_agent");
    }

    private static PluginRegistry registry() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new SubAgentPlugin());
        return registry;
    }

    private Session sessionWithVerifier() throws IOException {
        Path file = project.resolve(".mindconnect/agents/verifier.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "---\ndescription: Checks the build\n---\nYou verify.");
        return new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), CODER,
                Map.of(Session.WORKING_DIRECTORY, project.toString()), Instant.EPOCH);
    }

    private static List<ToolDefinition> offered(PluginRegistry registry, Session session) {
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        return registry.run(SessionHook.TOOL_OFFER, new AgentContext(session, CODER, TurnId.of("t1")),
                context -> tools.forSession(context.agent(), context.session()).toolDefinitions());
    }
}
