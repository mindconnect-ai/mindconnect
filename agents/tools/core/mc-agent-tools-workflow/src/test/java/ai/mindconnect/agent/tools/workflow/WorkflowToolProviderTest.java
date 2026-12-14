package ai.mindconnect.agent.tools.workflow;

import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tools.workflow.step.ToolCallData;
import ai.mindconnect.agent.tools.workflow.step.ToolInvokers;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.workflow.domain.AssignVariablesData;
import ai.mindconnect.workflow.domain.ForEachData;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.VariableAssignment;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.file.FileWorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ai.mindconnect.jackson.JsonMapperFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The provider's contract: one tool per persisted workflow ({@code workflow_<id>}), the LLM
 * parameter schema is the workflow's input schema, arguments are validated against it, and
 * the three engine outcomes (success / error via bad args / halt) come back as readable text.
 */
class WorkflowToolProviderTest {

    @TempDir
    Path dir;

    private FileWorkflowDataRepository repository;
    private WorkflowToolProvider provider;

    /** The "hello" seed in miniature: one assign step, result from the assigned variable. */
    private static WorkflowData greeting() {
        AssignVariablesData greet = new AssignVariablesData();
        greet.setName("greet");
        greet.setAssignResultToVar("greeting");
        greet.getVariableAssignments().add(new VariableAssignment("greeting", "Hello ${name}!"));

        WorkflowData wf = new WorkflowData();
        wf.setName("greeting");
        wf.setResultFrom("greeting");
        wf.addSteps(greet);
        wf.setParams(Schema.object()
                .prop("name", Schema.string().description("Who to greet"))
                .require("name"));
        return wf;
    }

    private static WorkflowData halting() {
        HaltData halt = new HaltData();
        halt.setName("wait-for-approval");
        halt.setResumeParams(Schema.object().prop("decision", Schema.enumOf("approve", "reject")));

        WorkflowData wf = new WorkflowData();
        wf.setName("halting");
        wf.addSteps(halt);
        return wf;
    }

    @BeforeEach
    void setUp() {
        repository = new FileWorkflowDataRepository(dir, () -> "test", new JsonMapperFactory(List.of()));
        repository.save("greeting", greeting());
        repository.save("halting", halting());

        provider = new WorkflowToolProvider();
        provider.bind(MapToolEnvironment.builder()
                .service(WorkflowDataRepository.class, repository)
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()))
                .build());
    }

    private Tool tool(String name) {
        // Mirrors the tool catalog's probe: null userId and sessionId must be tolerated.
        Optional<Tool> tool = provider.create(name,
                ToolBinding.of(name), Optional.of(ToolCallScope.NONE));
        assertThat(tool).isPresent();
        return tool.get();
    }

    /**
     * A workflow run as an agent tool acts for its caller: the scope the tool
     * was created with reaches the workflow's tool steps — not a detached one.
     */
    @Test
    void toolStepsRunOnBehalfOfTheCaller() {
        ToolCallData probe = new ToolCallData();
        probe.setName("probe");
        probe.setTool("probe_tool");
        probe.setArguments("{}");
        probe.setAssignResultToVar("out");
        WorkflowData wf = new WorkflowData();
        wf.setName("probing");
        wf.setResultFrom("out");
        wf.addSteps(probe);
        repository.save("probing", wf);

        List<ToolCallScope> scopes = new ArrayList<>();
        ToolInvokers.set((binding, args, scope) -> {
            scopes.add(scope);
            return "probed";
        });
        try {
            ToolCallScope alice = ToolCallScope.ofSession(UserId.of("alice"), SessionId.random());
            Tool tool = provider.create("workflow_probing", ToolBinding.of("workflow_probing"), Optional.of(alice))
                    .orElseThrow();

            assertThat(answer(tool, Map.of())).isEqualTo("probed");
            assertThat(scopes).containsExactly(alice);
        } finally {
            ToolInvokers.clear();
        }
    }

    /**
     * A library's scope binds a user to the calling thread alone: a parallel for-each hands it to the
     * threads its iterations run on, so each one works for that user, not for the scope fixed at start.
     */
    @Test
    void aParallelForEachRunsEachIterationAsTheUserTheRunIsFor() throws Exception {
        ToolCallData probe = new ToolCallData();
        probe.setName("probe");
        probe.setTool("probe_tool");
        probe.setArguments("{}");
        probe.setAssignResultToVar("out");
        ForEachData loop = new ForEachData();
        loop.setName("each");
        loop.setRunVar("item");
        loop.setLoopOver("items");
        loop.setParallel(true);
        loop.addSteps(probe);
        loop.setResultFrom("out");
        loop.setAssignResultToVar("outs");
        WorkflowData wf = new WorkflowData();
        wf.setName("fanning");
        wf.setResultFrom("outs");
        wf.addSteps(loop);
        repository.save("fanning", wf);

        ScopeSupplier scope = ScopeSupplier.withHome(new Namespace("test"));
        WorkflowToolProvider library = new WorkflowToolProvider();
        library.bind(MapToolEnvironment.builder()
                .service(WorkflowDataRepository.class, repository)
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()))
                .service(ScopeSupplier.class, scope)
                .build());
        List<Object> users = new java.util.concurrent.CopyOnWriteArrayList<>();
        ToolInvokers.set((binding, args, caller) -> {
            users.add(String.valueOf(scope.get().user()));
            return "probed";
        });
        try {
            Tool tool = library.create("workflow_fanning", ToolBinding.of("workflow_fanning"), Optional.empty())
                    .orElseThrow();

            String answer = scope.callIn(Scope.of(new Namespace("test"), UserId.of("alice")),
                    () -> answer(tool, Map.of("items", List.of("a", "b", "c"))));

            assertThat(answer).contains("probed");
            assertThat(users).containsExactly("alice", "alice", "alice");
        } finally {
            ToolInvokers.clear();
        }
    }

    @Test
    void offersOneToolPerPersistedWorkflow() {
        assertThat(provider.isAvailable()).isTrue();
        assertThat(provider.toolNames()).containsExactlyInAnyOrder("workflow_greeting", "workflow_halting");
    }

    @Test
    void workflowsCreatedAndDeletedAfterBindAreReflectedLive() {
        WorkflowData wf = greeting();
        wf.setName("later");
        repository.save("later", wf);
        assertThat(provider.toolNames()).contains("workflow_later");
        assertThat(answer(tool("workflow_later"), Map.of("name", "Ada"))).isEqualTo("Hello Ada!");

        repository.delete("later");
        assertThat(provider.toolNames()).doesNotContain("workflow_later");
    }

    @Test
    void parametersSchemaIsTheWorkflowInputSchema() {
        Map<String, Object> schema = tool("workflow_greeting").definition().parametersSchema();

        assertThat(schema).containsEntry("type", "object");
        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
        assertThat(properties).containsKey("name");
        assertThat(schema.get("required")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .containsExactly("name");
    }

    @Test
    void executesTheWorkflowWithLlmArguments() {
        String result = answer(tool("workflow_greeting"), Map.of("name", "David"));
        assertThat(result).isEqualTo("Hello David!");
    }

    @Test
    void rejectsArgumentsThatViolateTheSchema() {
        String result = answer(tool("workflow_greeting"), Map.of());
        assertThat(result).startsWith("Invalid arguments for workflow 'greeting'");
        assertThat(result).contains("name");
    }

    @Test
    void haltReportsWhatTheWorkflowIsWaitingFor() {
        String result = answer(tool("workflow_halting"), Map.of());
        assertThat(result).contains("halted");
        assertThat(result).contains("decision");
    }

    @Test
    void editedDefinitionAppliesOnNextExecutionWithoutRebinding() {
        Tool tool = tool("workflow_greeting");
        assertThat(answer(tool, Map.of("name", "David"))).isEqualTo("Hello David!");

        WorkflowData edited = greeting();
        edited.getSteps().clear();
        AssignVariablesData greet = new AssignVariablesData();
        greet.setName("greet");
        greet.setAssignResultToVar("greeting");
        greet.getVariableAssignments().add(new VariableAssignment("greeting", "Servus ${name}!"));
        edited.addSteps(greet);
        repository.save("greeting", edited);

        assertThat(answer(tool, Map.of("name", "David"))).isEqualTo("Servus David!");
    }

    /**
     * A workflow's {@code env} is the shared view: the namespace's and the server's values,
     * never what the calling user stored for themselves. Otherwise anyone who can write a
     * workflow that another user's agent calls reads that user's API keys.
     */
    @Test
    void aWorkflowSeesSharedVariablesButNotTheCallersOwn() {
        repository.save("env-probe", envProbe());
        ai.mindconnect.common.env.EnvVarResolver personal = new ai.mindconnect.common.env.EnvVarResolver() {
            @Override public Optional<String> get(String name) { return Optional.ofNullable(asMap().get(name)); }
            @Override public Map<String, String> asMap() { return Map.of("PROBE", "users-own-secret"); }
            @Override public boolean personal() { return true; }
        };
        provider.bind(MapToolEnvironment.builder()
                .service(WorkflowDataRepository.class, repository)
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()))
                .service(ai.mindconnect.common.env.EnvVarResolver.class, ai.mindconnect.common.env.EnvVarResolver.chain(
                        personal, ai.mindconnect.common.env.EnvVarResolver.of(Map.of("PROBE", "namespace-value"))))
                .build());

        assertThat(answer(tool("workflow_env-probe"), Map.of())).isEqualTo("namespace-value");
    }

    private static WorkflowData envProbe() {
        AssignVariablesData read = new AssignVariablesData();
        read.setName("read");
        read.setAssignResultToVar("probe");
        read.getVariableAssignments().add(new VariableAssignment("probe", "${env.PROBE}"));
        WorkflowData wf = new WorkflowData();
        wf.setName("env-probe");
        wf.setResultFrom("probe");
        wf.addSteps(read);
        return wf;
    }

    @Test
    void unknownWorkflowYieldsNoTool() {
        assertThat(provider.create("workflow_nope",
                ToolBinding.of("workflow_nope"),
                Optional.of(ToolCallScope.NONE))).isEmpty();
        assertThat(provider.create("not_a_workflow_tool",
                ToolBinding.of("not_a_workflow_tool"),
                Optional.of(ToolCallScope.NONE))).isEmpty();
    }

    /** The text {@code tool} answers {@code arguments} with. */
    private static String answer(Tool tool, Map<String, Object> arguments) {
        return ((ToolOutput.Completed) tool.execute(ToolCall.of("call", tool.definition().name(), arguments))).text();
    }
}
