package ai.mindconnect.agent.runtime.capabilities;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Interruption;
import ai.mindconnect.agent.runtime.api.domain.InterruptionAnswer;
import ai.mindconnect.agent.runtime.api.domain.ModelSettings;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.domain.ToolBinding;
import ai.mindconnect.agent.runtime.api.domain.TurnId;
import ai.mindconnect.agent.runtime.api.hook.AgentContext;
import ai.mindconnect.agent.runtime.api.hook.RuntimeHook;
import ai.mindconnect.agent.runtime.api.hook.ToolInvocation;
import ai.mindconnect.agent.runtime.api.port.out.AgentResolver;
import ai.mindconnect.agent.runtime.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.runtime.capabilities.permission.InMemoryApprovalMemory;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionEffect;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionPlugin;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionRule;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionRuleSource;
import ai.mindconnect.agent.runtime.capabilities.skill.SkillDefinition;
import ai.mindconnect.agent.runtime.capabilities.skill.SkillPlugin;
import ai.mindconnect.agent.runtime.capabilities.skill.SkillResolver;
import ai.mindconnect.agent.runtime.capabilities.skill.SkillSummary;
import ai.mindconnect.agent.runtime.capabilities.subagent.SubAgentPlugin;
import ai.mindconnect.agent.runtime.capabilities.toolsearch.InMemoryToolActivation;
import ai.mindconnect.agent.runtime.capabilities.toolsearch.ToolSearchPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Plays the engine's part by hand — runs the hook points the way an engine
 * would — to show that the capabilities need the API and nothing more.
 */
class CapabilitiesWithoutEngineTest {

    private static final Session SESSION = new Session(SessionId.of("s1"), UserId.of("ada"), null, null,
            Map.of(), Instant.EPOCH);
    private static final AgentDefinition RESEARCHER = new AgentDefinition("researcher", "Looks things up.",
            "You research.", ModelSettings.NONE, List.of(), 5, Map.of());
    private static final AgentDefinition LEAD = new AgentDefinition("lead", "Leads.", "You lead.",
            ModelSettings.NONE,
            List.of(ToolBinding.of("web_search"), ToolBinding.of("bash"), ToolBinding.deferred("read_pdf")),
            10, Map.of(SubAgentPlugin.SUB_AGENTS, List.of("researcher")));
    private static final AgentContext CONTEXT = new AgentContext(SESSION, LEAD, TurnId.of("t1"));

    private PluginRegistry registry;

    @BeforeEach
    void install_the_capabilities() {
        registry = new DefaultPluginRegistry();
        registry.contribute(AgentResolver.class, AgentResolver.of(List.of(LEAD, RESEARCHER)));
        registry.contribute(SkillResolver.class, skills(
                new SkillDefinition("citations", "How to cite sources.", "Cite like this.", List.of())));
        registry.contribute(SessionToolResolver.class,
                SessionToolResolver.of(ToolResolver.of(List.of(tool("web_search"), tool("bash"), tool("read_pdf")))));
        registry.install(new SkillPlugin());
        registry.install(new ToolSearchPlugin(new InMemoryToolActivation(ScopeSupplier.fixed(new Namespace("test")))));
        registry.install(new SubAgentPlugin(key -> true, SubAgentPlugin.DEFAULT_MAX_DEPTH));
        registry.install(new PermissionPlugin(PermissionEffect.ALLOW, new InMemoryApprovalMemory(ScopeSupplier.fixed(new Namespace("test")))));
        registry.contribute(PermissionRuleSource.class, session -> List.of(
                new PermissionRule("bash", PermissionEffect.ASK)));
        registry.start();
    }

    @Test
    void the_instructions_list_the_skills() {
        String instructions = registry.run(RuntimeHook.INSTRUCTIONS, CONTEXT, context -> context.agent().instructions());

        assertThat(instructions).startsWith("You lead.").contains("citations: How to cite sources.");
    }

    @Test
    void an_agent_that_picks_its_skills_sees_and_loads_only_those() {
        AgentDefinition picky = new AgentDefinition("picky", "Picks.", "You pick.", ModelSettings.NONE, List.of(), 5,
                Map.of(SkillPlugin.SKILLS, List.of("other")));
        AgentContext context = new AgentContext(SESSION, picky, CONTEXT.turnId());
        ToolCall load = new ToolCall("c1", "skill", Map.of("name", "citations"));

        assertThat(registry.run(RuntimeHook.INSTRUCTIONS, context, asked -> asked.agent().instructions()))
                .isEqualTo("You pick.");
        assertThat(run(new ToolInvocation(context, load, Optional.empty())))
                .isEqualTo(ToolOutput.failed("Error: there is no skill named citations"));
        assertThat(run(new ToolInvocation(CONTEXT, load, Optional.empty()))).isEqualTo(ToolOutput.ok("Cite like this."));
    }

    @Test
    void the_offer_holds_back_deferred_tools_and_adds_what_the_capabilities_bring() {
        assertThat(offeredNames()).containsExactlyInAnyOrder(
                "web_search", "bash", "skill", "tool_search", "run_agent", "run_agents", "list_agents");
    }

    @Test
    void a_denied_tool_is_not_offered() {
        registry.contribute(PermissionRuleSource.class, session -> List.of(
                new PermissionRule("web_search", PermissionEffect.DENY)));

        assertThat(offeredNames()).doesNotContain("web_search").contains("bash");
    }

    @Test
    void a_tool_the_agent_wants_approved_asks_although_no_rule_does() {
        AgentDefinition careful = new AgentDefinition("careful", "Asks first.", "You ask first.", ModelSettings.NONE,
                List.of(new ToolBinding("web_search", false, Map.of(PermissionPlugin.NEEDS_APPROVAL, true))),
                5, Map.of());
        ToolCall call = new ToolCall("c1", "web_search", Map.of());

        ToolOutput asked = run(new ToolInvocation(
                new AgentContext(SESSION, careful, CONTEXT.turnId()), call, Optional.empty()));
        ToolOutput byAnotherAgent = run(new ToolInvocation(CONTEXT, call, Optional.empty()));

        assertThat(asked).isInstanceOf(ToolOutput.Interrupted.class);
        assertThat(byAnotherAgent).isEqualTo(ToolOutput.ok("ran web_search"));
    }

    @Test
    void a_tool_that_asks_interrupts_and_runs_once_approved() {
        ToolCall call = new ToolCall("c1", "bash", Map.of());

        ToolOutput first = run(new ToolInvocation(CONTEXT, call, Optional.empty()));
        ToolOutput second = run(new ToolInvocation(CONTEXT, call, Optional.of(InterruptionAnswer.approve("i1"))));

        assertThat(first).isInstanceOfSatisfying(ToolOutput.Interrupted.class,
                interrupted -> assertThat(interrupted.kind()).isEqualTo(Interruption.TOOL_APPROVAL));
        assertThat(second).isEqualTo(ToolOutput.ok("ran bash"));
    }

    @Test
    void an_agent_that_names_sub_agents_can_hand_them_tasks_and_see_who_there_is() {
        SessionToolResolver tools = SessionToolResolver.firstOf(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(LEAD, SESSION).resolve("run_agent")).isPresent();
        assertThat(tools.forSession(LEAD, SESSION).resolve("run_agents")).isPresent();
        assertThat(tools.forSession(LEAD, SESSION).resolve("list_agents").orElseThrow()
                .execute(new ToolCall("c1", "list_agents", Map.of())))
                .isEqualTo(ToolOutput.ok("- researcher: Looks things up."));
        // An agent that names none has nobody to hand a task to.
        assertThat(tools.forSession(RESEARCHER, SESSION).resolve("run_agent")).isEmpty();
    }

    @Test
    void a_task_for_an_agent_the_caller_does_not_name_is_refused_with_who_there_is() {
        SessionToolResolver tools = SessionToolResolver.firstOf(() -> registry.all(SessionToolResolver.class));

        ToolOutput refused = tools.forSession(LEAD, SESSION).resolve("run_agent").orElseThrow().execute(
                new ToolCall("c1", "run_agent", Map.of("name", "lead", "message", "Lead yourself.")));

        assertThat(refused).isEqualTo(ToolOutput.failed(
                "Error: there is no agent named lead you can call. Available to you: researcher"));
    }

    @Test
    void an_agent_marked_not_callable_is_neither_listed_nor_called_whatever_the_roster_says() {
        AgentDefinition titles = new AgentDefinition("titles", "Names chats.", "You name.", ModelSettings.NONE,
                List.of(), 5, Map.of(SubAgentPlugin.CALLABLE, false));
        AgentDefinition lead = new AgentDefinition("lead", "Leads.", "You lead.", ModelSettings.NONE, List.of(), 10,
                Map.of(SubAgentPlugin.SUB_AGENTS, List.of("researcher", "titles")));
        registry.contribute(AgentResolver.class, AgentResolver.of(List.of(titles)));
        SessionToolResolver tools = SessionToolResolver.firstOf(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(lead, SESSION).resolve("list_agents").orElseThrow()
                .execute(new ToolCall("c1", "list_agents", Map.of())))
                .isEqualTo(ToolOutput.ok("- researcher: Looks things up."));
        assertThat(tools.forSession(lead, SESSION).resolve("run_agent").orElseThrow().execute(
                new ToolCall("c2", "run_agent", Map.of("name", "titles", "message", "Name this."))))
                .asString().contains("there is no agent named titles you can call");
    }

    @Test
    void a_projects_agents_are_listed_first_and_called_without_being_named_and_stand_in_for_a_named_one() {
        AgentDefinition checker = new AgentDefinition("checker", "Checks this project.", "You check.",
                ModelSettings.NONE, List.of(), 5, Map.of());
        AgentDefinition researcher = new AgentDefinition("researcher", "Knows this project.", "You research here.",
                ModelSettings.NONE, List.of(), 5, Map.of());
        registry.contribute(ai.mindconnect.agent.runtime.capabilities.subagent.ProjectAgentSource.class,
                (caller, session) -> List.of(checker, researcher));
        SessionToolResolver tools = SessionToolResolver.firstOf(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(LEAD, SESSION).resolve("list_agents").orElseThrow()
                .execute(new ToolCall("c1", "list_agents", Map.of())))
                .isEqualTo(ToolOutput.ok("- checker (this project): Checks this project.\n"
                        + "- researcher (this project): Knows this project."));
        assertThat(offered().stream().filter(tool -> tool.name().equals("run_agent")).findFirst().orElseThrow()
                .description()).endsWith("Available to you: checker, researcher.");
    }

    /** What the offer hook adds for the lead, whatever the lead itself binds. */
    private List<ToolDefinition> offered() {
        SessionToolResolver tools = SessionToolResolver.firstOf(() -> registry.all(SessionToolResolver.class));
        return registry.run(RuntimeHook.TOOL_OFFER, CONTEXT,
                context -> tools.forSession(context.agent(), context.session()).tools());
    }

    private List<String> offeredNames() {
        SessionToolResolver tools = SessionToolResolver.firstOf(() -> registry.all(SessionToolResolver.class));
        return registry.run(RuntimeHook.TOOL_OFFER, CONTEXT, context ->
                        tools.forSession(context.agent(), context.session()).tools().stream()
                        .filter(tool -> context.agent().uses(tool.name()))
                        .toList())
                .stream().map(ToolDefinition::name).toList();
    }

    private ToolOutput run(ToolInvocation invocation) {
        SessionToolResolver tools = SessionToolResolver.firstOf(() -> registry.all(SessionToolResolver.class));
        return registry.run(RuntimeHook.TOOL_CALL, invocation, running ->
                tools.forSession(LEAD, SESSION).resolve(running.call().toolName()).orElseThrow().execute(running.call()));
    }

    private static SkillResolver skills(SkillDefinition... skills) {
        return new SkillResolver() {
            @Override
            public List<SkillSummary> skills(Session session) {
                return List.of(skills).stream()
                        .map(skill -> new SkillSummary(skill.name(), skill.description())).toList();
            }

            @Override
            public Optional<SkillDefinition> resolve(String skillName, Session session) {
                return List.of(skills).stream().filter(skill -> skill.name().equals(skillName)).findFirst();
            }
        };
    }

    private static Tool tool(String name) {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object"));
            }

            @Override
            public ToolOutput execute(ToolCall call) {
                return ToolOutput.ok("ran " + name);
            }
        };
    }
}
