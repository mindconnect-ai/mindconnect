package ai.mindconnect.agent.plugin;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.service.DefaultSessionService;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionFork;
import ai.mindconnect.agent.session.service.SessionUsageReader;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.loop.domain.AgentTask;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import ai.mindconnect.agent.session.plugin.SessionPlugin;
import static org.assertj.core.api.Assertions.assertThat;
import ai.mindconnect.agent.session.port.out.SessionSubAgentSource;
import ai.mindconnect.agent.session.domain.AgentMetadata;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.plugin.skill.SkillPlugin;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.plugin.toolsearch.ToolSearchPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Plays the turn service's part by hand — runs the hook points the way a turn service
 * would — to show that the plugins need the API and nothing more.
 */
class PluginsWithoutTaskQueueTest {

    private static final Session SESSION = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null,
            Map.of(), Instant.EPOCH);
    private static final AgentDefinition RESEARCHER = AgentDefinition.builder()
            .name("researcher")
            .description("Looks things up.")
            .instructions("You research.")
            .model("any")
            .maxRounds(5)
            .build();
    private static final AgentDefinition LEAD = AgentDefinition.builder()
            .name("lead")
            .description("Leads.")
            .instructions("You lead.")
            .model("any")
            .toolBindings(List.of(ToolBinding.of("web_search"), ToolBinding.of("bash"), ToolBinding.deferred("read_pdf")))
            .maxRounds(10)
            .subAgents(List.of("researcher"))
            .build();
    private static final AgentContext CONTEXT = new AgentContext(SESSION, LEAD, TurnId.of("t1"));

    private PluginRegistry registry;

    @BeforeEach
    void install_the_capabilities() {
        registry = new DefaultPluginRegistry();
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(LEAD, RESEARCHER)));
        registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(SkillResolver.of(
                SkillDefinition.of("citations", "How to cite sources.", "Cite like this."))));
        registry.contribute(SessionToolResolver.class,
                SessionToolResolver.of(ToolResolver.of(List.of(tool("web_search"), tool("bash"), tool("read_pdf")))));
        registry.install(new SkillPlugin());
        registry.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(new Namespace("test")));
        // What the plugins keep of a session they keep with it: the session's store, and the session in it.
        registry.install(new SessionPlugin());
        // Sessions are opened as the turn service would open them: sub-agent sessions need it.
        registry.provide(SessionService.class, () -> new DefaultSessionService(registry.get(SessionStore.class),
                registry.get(SessionRepository.class),
                new SessionFork(registry.get(SessionStore.class)),
                new SessionUsageReader(registry.get(SessionStore.class), registry.get(SessionRepository.class),
                        turnId -> Optional.empty()),
                new SessionEventHub(registry.get(SessionStore.class), registry.get(ScopeSupplier.class),
                        new SessionEventHub.Contributed(List::of, List::of), List::of)));
        registry.install(new ToolSearchPlugin());
        registry.install(new SubAgentPlugin());
        registry.install(new PermissionPlugin());
        registry.contribute(PermissionRuleSource.class, session -> List.of(
                new PermissionRule("bash", PermissionEffect.ASK)));
        registry.start();
        registry.get(SessionStore.class).create(SESSION);
    }

    @Test
    void the_instructions_list_the_skills() {
        assertThat(instructions(CONTEXT)).contains("citations: How to cite sources.");
    }

    @Test
    void an_agent_that_picks_its_skills_sees_and_loads_only_those() {
        AgentDefinition picky = AgentDefinition.builder()
                .name("picky")
                .description("Picks.")
                .instructions("You pick.")
                .model("any")
                .maxRounds(5)
                .skills(List.of("other"))
                .build();
        AgentContext context = new AgentContext(SESSION, picky, CONTEXT.turnId());
        ToolCall load = ToolCall.of("c1", "skill", Map.of("name", "citations"));

        assertThat(instructions(context)).isEqualTo("You pick.");
        assertThat(run(new ToolInvocation(context, load, Optional.empty())))
                .isEqualTo(ToolOutput.failed("Error: there is no skill named citations"));
        assertThat(run(new ToolInvocation(CONTEXT, load, Optional.empty()))).isEqualTo(ToolOutput.ok("Cite like this."));
    }

    @Test
    void the_offer_holds_back_deferred_tools_and_adds_what_the_capabilities_bring() {
        assertThat(offeredNames()).containsExactlyInAnyOrder(
                "web_search", "bash", "skill", "tool_search", "run_agent", "run_agents", "list_agents", "send_to_agent");
    }

    @Test
    void a_held_back_tool_found_under_its_own_name_is_offered_under_the_alias_the_agent_binds_it_by() {
        AgentDefinition aliasing = AgentDefinition.builder()
                .name("reader")
                .description("Reads.")
                .instructions("You read.")
                .model("any")
                .toolBindings(List.of(ToolBinding.deferred("pdf").forTool("read_pdf")))
                .maxRounds(5)
                .build();
        AgentContext context = new AgentContext(SESSION, aliasing, TurnId.of("t1"));
        ToolDefinition pdf = new ToolDefinition("pdf", "Reads a PDF.", Map.of("type", "object"));

        List<String> before = registry.run(SessionHook.TOOL_OFFER, context, asked -> List.of(pdf)).stream()
                .map(ToolDefinition::name).toList();
        registry.get(ai.mindconnect.agent.session.port.out.ToolActivation.class).activate(SESSION.id(),
                List.of("read_pdf"));
        List<String> after = registry.run(SessionHook.TOOL_OFFER, context, asked -> List.of(pdf)).stream()
                .map(ToolDefinition::name).toList();

        assertThat(before).doesNotContain("pdf");
        assertThat(after).contains("pdf");
    }

    @Test
    void the_catalog_shows_the_sub_agent_tools_as_an_agent_in_a_session_gets_them() {
        List<ToolDefinition> offered = offered();

        assertThat(SubAgentPlugin.catalogued()).extracting(ToolDefinition::name).containsExactly(
                "run_agent", "run_agents", "list_agents", "send_to_agent", "send_to_parent");
        for (String name : List.of("run_agent", "run_agents", "list_agents", "send_to_agent")) {
            ToolDefinition catalogued = SubAgentPlugin.catalogued().stream()
                    .filter(tool -> tool.name().equals(name)).findFirst().orElseThrow();
            ToolDefinition got = offered.stream().filter(tool -> tool.name().equals(name)).findFirst().orElseThrow();
            // The agent gets the names of whom it may call besides; a catalog is for no caller.
            assertThat(got.description()).startsWith(catalogued.description());
            assertThat(got.parametersSchema()).isEqualTo(catalogued.parametersSchema());
        }
    }

    @Test
    void a_denied_tool_is_not_offered() {
        registry.contribute(PermissionRuleSource.class, session -> List.of(
                new PermissionRule("web_search", PermissionEffect.DENY)));

        assertThat(offeredNames()).doesNotContain("web_search").contains("bash");
    }

    @Test
    void a_tool_the_agent_wants_approved_asks_although_no_rule_does() {
        AgentDefinition careful = AgentDefinition.builder()
                .name("careful")
                .description("Asks first.")
                .instructions("You ask first.")
                .model("any")
                .toolBindings(List.of(new ToolBinding("web_search", false, Map.of(ToolBinding.NEEDS_APPROVAL, true))))
                .maxRounds(5)
                .build();
        ToolCall call = ToolCall.of("c1", "web_search", Map.of());

        ToolOutput asked = run(new ToolInvocation(
                new AgentContext(SESSION, careful, CONTEXT.turnId()), call, Optional.empty()));
        ToolOutput byAnotherAgent = run(new ToolInvocation(CONTEXT, call, Optional.empty()));

        assertThat(asked).isInstanceOf(ToolOutput.Interrupted.class);
        assertThat(byAnotherAgent).isEqualTo(ToolOutput.ok("ran web_search"));
    }

    @Test
    void a_tool_that_asks_interrupts_and_runs_once_approved() {
        ToolCall call = ToolCall.of("c1", "bash", Map.of());

        ToolOutput first = run(new ToolInvocation(CONTEXT, call, Optional.empty()));
        ToolOutput second = run(new ToolInvocation(CONTEXT, call, Optional.of(InterruptionAnswer.approve("i1"))));

        assertThat(first).isInstanceOfSatisfying(ToolOutput.Interrupted.class,
                interrupted -> assertThat(interrupted.kind()).isEqualTo(Interruption.TOOL_APPROVAL));
        assertThat(second).isEqualTo(ToolOutput.ok("ran bash"));
    }

    @Test
    void an_agent_that_names_sub_agents_can_hand_them_tasks_and_see_who_there_is() {
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(LEAD, SESSION).resolve("run_agent")).isPresent();
        assertThat(tools.forSession(LEAD, SESSION).resolve("run_agents")).isPresent();
        assertThat(tools.forSession(LEAD, SESSION).resolve("list_agents").orElseThrow()
                .execute(ToolCall.of("c1", "list_agents", Map.of())))
                .isEqualTo(ToolOutput.ok("- researcher: Looks things up."));
        // An agent that names none has nobody to hand a task to.
        assertThat(tools.forSession(RESEARCHER, SESSION).resolve("run_agent")).isEmpty();
    }

    @Test
    void a_task_for_an_agent_the_caller_does_not_name_is_refused_with_who_there_is() {
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));

        ToolOutput refused = tools.forSession(LEAD, SESSION).resolve("run_agent").orElseThrow().execute(
                ToolCall.of("c1", "run_agent", Map.of("name", "lead", "message", "Lead yourself.")));

        assertThat(refused).isEqualTo(ToolOutput.failed(
                "Error: there is no agent named lead you can call. Available to you: researcher"));
    }

    @Test
    void an_agent_marked_not_callable_is_neither_listed_nor_called_even_when_the_caller_names_it() {
        AgentDefinition titles = AgentDefinition.builder()
                .name("titles")
                .description("Names chats.")
                .instructions("You name.")
                .model("any")
                .maxRounds(5)
                .metadata(AgentMetadata.CALLABLE, false)
                .build();
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .maxRounds(10)
                .subAgents(List.of("researcher", "titles"))
                .build();
        registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(AgentResolver.of(titles)));
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(lead, SESSION).resolve("list_agents").orElseThrow()
                .execute(ToolCall.of("c1", "list_agents", Map.of())))
                .isEqualTo(ToolOutput.ok("- researcher: Looks things up."));
        assertThat(tools.forSession(lead, SESSION).resolve("run_agent").orElseThrow().execute(
                ToolCall.of("c2", "run_agent", Map.of("name", "titles", "message", "Name this."))))
                .asString().contains("there is no agent named titles you can call");
    }

    @Test
    void a_projects_agents_are_listed_first_and_called_without_being_named_and_stand_in_for_a_named_one() {
        AgentDefinition checker = AgentDefinition.builder()
                .name("checker")
                .description("Checks this project.")
                .instructions("You check.")
                .model("any")
                .maxRounds(5)
                .build();
        AgentDefinition researcher = AgentDefinition.builder()
                .name("researcher")
                .description("Knows this project.")
                .instructions("You research here.")
                .model("any")
                .maxRounds(5)
                .build();
        registry.contribute(SessionSubAgentSource.class,
                (caller, session) -> List.of(checker.toBuilder().metadata(SubAgentToolResolver.ORIGIN, "this project").build(),
                        researcher.toBuilder().metadata(SubAgentToolResolver.ORIGIN, "this project").build()));
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(LEAD, SESSION).resolve("list_agents").orElseThrow()
                .execute(ToolCall.of("c1", "list_agents", Map.of())))
                .isEqualTo(ToolOutput.ok("- checker (this project): Checks this project.\n"
                        + "- researcher (this project): Knows this project."));
        assertThat(offered().stream().filter(tool -> tool.name().equals("run_agent")).findFirst().orElseThrow()
                .description()).endsWith("Available to you: checker, researcher.");
    }

    @Test
    void an_agent_that_names_none_is_offered_the_sub_agent_tools_for_the_agents_its_session_brings() {
        AgentDefinition checker = AgentDefinition.builder()
                .name("checker")
                .description("Checks this project.")
                .instructions("You check.")
                .model("any")
                .maxRounds(5)
                .build();
        registry.contribute(SessionSubAgentSource.class,
                (caller, session) -> List.of(checker.toBuilder().metadata(SubAgentToolResolver.ORIGIN, "this project").build()));
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(RESEARCHER, SESSION).resolve("run_agent")).isPresent();
        assertThat(offeredTo(RESEARCHER)).contains("run_agent", "send_to_agent");
    }

    @Test
    void an_agent_the_session_brings_is_not_offered_itself() {
        AgentDefinition checker = AgentDefinition.builder()
                .name("checker")
                .description("Checks this project.")
                .instructions("You check.")
                .model("any")
                .maxRounds(5)
                .build();
        registry.contribute(SessionSubAgentSource.class,
                (caller, session) -> List.of(checker.toBuilder().metadata(SubAgentToolResolver.ORIGIN, "this project").build()));
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(checker, SESSION).resolve("run_agent")).isEmpty();
        assertThat(offeredTo(checker)).doesNotContain("run_agent", "send_to_agent");
    }

    @Test
    void an_agent_that_names_none_in_a_session_that_brings_none_is_offered_no_sub_agent_tools() {
        registry.contribute(SessionSubAgentSource.class, (caller, session) -> List.of());
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));

        assertThat(tools.forSession(RESEARCHER, SESSION).resolve("run_agent")).isEmpty();
        assertThat(offeredTo(RESEARCHER)).doesNotContain("run_agent", "send_to_agent");
    }

    @Test
    void send_to_agent_is_offered_where_run_agent_is_and_reaches_only_the_callers_named_sub_agent_sessions() {
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        ChildSessionFactory children = registry.get(ChildSessionFactory.class);
        Session other = new Session(SessionId.of("s2"), UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.EPOCH);
        registry.get(SessionStore.class).create(other);
        Session own = children.open(List.of(new AgentTask("researcher", "Look.", null, false, false)), LEAD, SESSION, "c1")
                .get(0);
        children.open(List.of(new AgentTask("researcher", "Look.", "foreign", false, false)), LEAD, other, "c2");
        Tool sendToAgent = tools.forSession(LEAD, SESSION).resolve("send_to_agent").orElseThrow();

        assertThat(own.metadata()).containsEntry(Session.SUB_AGENT_SESSION_NAME, "researcher-1")
                .containsEntry(Session.PARENT_TOOL_CALL_ID, "c1");
        assertThat(sendToAgent.execute(ToolCall.of("c3", "send_to_agent",
                Map.of("session", "Researcher-1", "message", "Shorter, please."))))
                .isEqualTo(ToolOutput.delegate(new AgentTask("researcher", "Shorter, please.", "Researcher-1", true, false)));
        // Another session's sub-agent session is not reached by its name; the error lists the caller's own.
        assertThat(sendToAgent.execute(ToolCall.of("c4", "send_to_agent",
                Map.of("session", "foreign", "message", "Hello."))))
                .isEqualTo(ToolOutput.failed("Error: you have no sub-agent session named foreign. Yours: researcher-1"));
        assertThat(tools.forSession(RESEARCHER, SESSION).resolve("send_to_agent")).isEmpty();
    }

    @Test
    void sub_agent_sessions_are_named_per_caller_and_a_name_is_never_given_twice() {
        ChildSessionFactory children = registry.get(ChildSessionFactory.class);
        Session other = new Session(SessionId.of("s2"), UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.EPOCH);
        registry.get(SessionStore.class).create(other);
        AgentTask unnamed = new AgentTask("researcher", "Look.", null, false, false);

        List<Session> first = children.open(List.of(unnamed, unnamed), LEAD, SESSION, "c1");
        Session second = children.open(List.of(unnamed), LEAD, SESSION, "c2").get(0);
        Session given = children.open(List.of(new AgentTask("researcher", "Look.", "scout", false, false)), LEAD, SESSION,
                "c3").get(0);
        Session elsewhere = children.open(List.of(unnamed), LEAD, other, "c4").get(0);

        assertThat(first).extracting(session -> session.metadata().get(Session.SUB_AGENT_SESSION_NAME))
                .containsExactly("researcher-1", "researcher-2");
        assertThat(second.metadata()).containsEntry(Session.SUB_AGENT_SESSION_NAME, "researcher-3");
        assertThat(given.metadata()).containsEntry(Session.SUB_AGENT_SESSION_NAME, "scout");
        assertThat(elsewhere.metadata()).containsEntry(Session.SUB_AGENT_SESSION_NAME, "researcher-1");
        assertThat(children.subAgentSession("scout", SESSION).id()).isEqualTo(given.id());
        // A name taken, or two tasks of one call with the same name: refused, and nothing is opened.
        AgentTask scoutAgain = new AgentTask("researcher", "Again.", "Scout", false, false);
        AgentTask fresh = new AgentTask("researcher", "New.", "fresh", false, false);
        assertThatThrownBy(() -> children.open(List.of(fresh, scoutAgain), LEAD, SESSION, "c5"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("you already have a sub-agent session named Scout; continue it with send_to_agent, "
                        + "or give the new one another name");
        assertThatThrownBy(() -> children.open(List.of(fresh, fresh), LEAD, SESSION, "c6"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("two tasks name the session fresh; give each its own name");
        assertThatThrownBy(() -> children.subAgentSession("fresh", SESSION))
                .hasMessage("you have no sub-agent session named fresh. "
                        + "Yours: researcher-1, researcher-2, researcher-3, scout");
    }

    /** What the offer hook adds for the lead, whatever the lead itself binds. */
    private List<ToolDefinition> offered() {
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        return registry.run(SessionHook.TOOL_OFFER, CONTEXT,
                context -> tools.forSession(context.agent(), context.session()).toolDefinitions());
    }

    /** The names of what the offer hook adds for {@code agent}, whatever it binds itself. */
    private List<String> offeredTo(AgentDefinition agent) {
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        return registry.run(SessionHook.TOOL_OFFER, new AgentContext(SESSION, agent, TurnId.of("t1")),
                context -> tools.forSession(context.agent(), context.session()).toolDefinitions()).stream()
                .map(ToolDefinition::name).toList();
    }

    private List<String> offeredNames() {
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        // The hooks, then the step the runtime takes after them.
        return PermissionPlugin.withoutDenied(registry, CONTEXT, registry.run(SessionHook.TOOL_OFFER, CONTEXT, context ->
                        tools.forSession(context.agent(), context.session()).toolDefinitions().stream()
                        .filter(tool -> context.agent().uses(tool.name()))
                        .toList()))
                .stream().map(ToolDefinition::name).toList();
    }

    private String instructions(AgentContext context) {
        return registry.run(SessionHook.INSTRUCTIONS, context, asked -> asked.agent().instructions());
    }

    private ToolOutput run(ToolInvocation invocation) {
        SessionToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        return registry.run(SessionHook.TOOL_CALL, invocation, running ->
                tools.forSession(running.context().agent(), running.context().session())
                        .resolve(running.call().toolName()).orElseThrow().execute(running.call()));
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
