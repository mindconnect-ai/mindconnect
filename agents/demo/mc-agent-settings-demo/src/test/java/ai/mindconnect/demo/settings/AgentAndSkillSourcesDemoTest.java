package ai.mindconnect.demo.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.jdbc.plugin.DataSourceSetting;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;

/**
 * Agents and skills from three places at once: the stored ones — in Postgres, or on files where no database
 * answers — the user's home and the project a session works in. The {@link PersistenceSetting} says where the
 * stored ones are kept; {@code home(...)} switches the home's and the project's files on.
 *
 * <p>Who wins a name:
 * <ul>
 *   <li>a stored agent is an agent a session is opened on; the agents of the home ({@code agents/*.md}) and
 *       of the project ({@code .mindconnect/agents/*.md}) are sub-agents every agent may hand a task to, and
 *       of two of one name the project's stands in for the home's;</li>
 *   <li>a skill of a file — the home's {@code skills/<name>/SKILL.md} or the project's
 *       {@code .mindconnect/skills/<name>/SKILL.md} — stands in for a stored skill of the same name.</li>
 * </ul>
 * The demo checks what the model is offered on the first turn, and which reviewer answers.
 */
class AgentAndSkillSourcesDemoTest {

    static final UserId ADA = UserId.of("ada");
    static final AgentDefinition LEAD = AgentDefinition.of("lead", "fast").withInstructions("You lead.");

    @TempDir
    Path home;

    @TempDir
    Path project;

    /** The lead hands the review to the sub-agent named reviewer; who answers shows which reviewer won. */
    private final ScriptedModel reviewer = new ScriptedModel().alwaysAnswer("Looks good.");
    private final ScriptedModel lead = new ScriptedModel()
            .callTool("run_agent", Map.of("name", "reviewer", "message", "Review the change."))
            .answer("Done.");
    private final ScriptedModel model = new ScriptedModel().alwaysAnswer("A title.")
            .forAgent("You lead.", lead)
            .forRequests(request -> request.instructions().contains("You review"), reviewer);

    @Test
    void stored_in_postgres_beside_the_home_and_the_project() throws IOException {
        DataSourceSetting database = DemoDatabase.freshSchema();

        offersEveryAgentAndSkill(PersistenceSetting.of(Persistence.POSTGRES), database);
    }

    @Test
    void stored_on_files_beside_the_home_and_the_project() throws IOException {
        offersEveryAgentAndSkill(PersistenceSetting.of(Persistence.FILE));
    }

    private void offersEveryAgentAndSkill(Object... settings) throws IOException {
        write(home.resolve("skills/home-notes/SKILL.md"), skill("home-notes", "Notes the user keeps at home"));
        write(home.resolve("agents/helper.md"), agent("Helps from home", "You help."));
        write(home.resolve("agents/reviewer.md"), agent("Reviews", "You review as the user likes it."));
        write(project.resolve(".mindconnect/skills/project-build/SKILL.md"), skill("project-build", "How the project builds"));
        write(project.resolve(".mindconnect/skills/style/SKILL.md"), skill("style", "The style of the project"));
        write(project.resolve(".mindconnect/agents/reviewer.md"), agent("Reviews", "You review as the project likes it."));
        write(project.resolve(".mindconnect/agents/verifier.md"), agent("Checks the build", "You verify."));
        PluginRegistry registry = new DefaultPluginRegistry();

        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder().modelGateway(model).home(home).registry(registry);
        for (Object setting : settings) {
            builder.setting(setting);
        }
        try (LocalManagementRuntime runtime = builder.build()) {
            // The stored ones: an agent and two skills, one with the name of a project's skill.
            ManagementRuntime ada = runtime.in(Scope.local().withUser(ADA));
            ManagedAgent lead = ada.agentManagement().create(ManagedAgent.of(LEAD));
            SkillRepository skills = registry.get(SkillRepository.class);
            skills.save(Skill.create("glossary", "The words of the company", "Use the glossary.", List.of()));
            skills.save(Skill.create("style", "The style of the company", "Write formally.", List.of()));

            try (ManagedSessionHandle session = ada.openSession(SessionSpec.of(ADA, lead.definition()).inDirectory(project))) {
                session.ask("Hello?");
            }
        }

        LlmPrompt asked = lead.requests().get(0).prompt();
        // Skills of all three places; of the two named style, the project's file.
        assertThat(asked.instructions()).contains("glossary", "home-notes", "project-build", "The style of the project")
                .doesNotContain("The style of the company");
        // Sub-agents of the home and the project; of the two named reviewer, the project's answered.
        assertThat(asked.tools()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("helper", "reviewer", "verifier");
        assertThat(reviewer.requests()).singleElement().extracting(ScriptedModel.Request::instructions).asString()
                .contains("You review as the project likes it.").doesNotContain("as the user likes it");
    }

    private static String skill(String name, String description) {
        return "---\nname: " + name + "\ndescription: " + description + "\n---\nFollow it.\n";
    }

    private static String agent(String description, String instructions) {
        return "---\ndescription: " + description + "\n---\n" + instructions + "\n";
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
