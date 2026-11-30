package ai.mindconnect.agent.tools.workflow;

import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolCall;
import java.util.Optional;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tools.workflow.step.ToolCallData;
import ai.mindconnect.agent.tools.workflow.step.ToolInvoker;
import ai.mindconnect.agent.tools.workflow.step.ToolInvokers;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.workflow.domain.AssignVariablesData;
import ai.mindconnect.workflow.domain.VariableAssignment;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.file.FileWorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import ai.mindconnect.jackson.JsonMapperFactory;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the model passes to a {@code workflow_<id>} tool, and what a tool or agent step
 * hands back, is data. A string that happens to look like a script expression
 * ({@code mini: …}, {@code js: …}) must arrive in the workflow as that string — evaluating
 * it would let a prompt injection run arbitrary code on the server. Expressions written
 * into the workflow definition itself keep being evaluated.
 */
class WorkflowToolDataIsNotCodeTest {

    /** Evaluates to {@code java.lang.String} — proof that a string was run as MiniScript. */
    private static final String PAYLOAD = "mini: \"x\".getClass().getName()";

    @TempDir
    Path dir;

    private FileWorkflowDataRepository repository;
    private WorkflowToolProvider provider;

    @BeforeEach
    void setUp() {
        repository = new FileWorkflowDataRepository(dir, () -> "test", new JsonMapperFactory(List.of()));
        provider = new WorkflowToolProvider();
        provider.bind(MapToolEnvironment.builder()
                .service(WorkflowDataRepository.class, repository)
                .service(JsonMapperFactory.class, new JsonMapperFactory(List.of()))
                .build());
    }

    @AfterEach
    void tearDown() {
        ToolInvokers.clear();
    }

    private Tool tool(String workflowId) {
        return provider.create("workflow_" + workflowId, ToolBinding.of("workflow_" + workflowId),
                Optional.of(new ToolCallScope(null, null, null))).orElseThrow();
    }

    /** A workflow whose result is its input {@code text}, untouched. */
    private void saveEcho() {
        WorkflowData wf = new WorkflowData();
        wf.setName("echo");
        wf.setResultFrom("text");
        wf.setParams(Schema.object().prop("text", Schema.string()).require("text"));
        repository.save("echo", wf);
    }

    @Test
    void anArgumentThatLooksLikeAScriptStaysAString() {
        saveEcho();

        assertThat(answer(tool("echo"), Map.of("text", PAYLOAD))).isEqualTo(PAYLOAD);
    }

    @Test
    void aToolResultThatLooksLikeAScriptStaysAString() {
        ToolCallData fetch = new ToolCallData();
        fetch.setName("fetch");
        fetch.setTool("web_fetch");
        fetch.setArguments("{}");
        fetch.setAssignResultToVar("page");
        WorkflowData wf = new WorkflowData();
        wf.setName("fetching");
        wf.setResultFrom("page");
        wf.addSteps(fetch);
        repository.save("fetching", wf);

        // A web page, a mail, another agent's answer — whatever the tool returns.
        ToolInvokers.set((tool, args) -> PAYLOAD);

        assertThat(answer(tool("fetching"), Map.of())).isEqualTo(PAYLOAD);
    }

    @Test
    void anExpressionInTheDefinitionIsStillEvaluated() {
        AssignVariablesData measure = new AssignVariablesData();
        measure.setName("measure");
        measure.getVariableAssignments().add(new VariableAssignment("size", "mini: text.length()"));
        WorkflowData wf = new WorkflowData();
        wf.setName("measuring");
        wf.setResultFrom("size");
        wf.addSteps(measure);
        wf.setParams(Schema.object().prop("text", Schema.string()).require("text"));
        repository.save("measuring", wf);

        assertThat(answer(tool("measuring"), Map.of("text", PAYLOAD)))
                .isEqualTo(String.valueOf(PAYLOAD.length()));
    }

    /**
     * {@code ${…}} inside a script expression used to be pasted into the script's text
     * before it ran, so a value closing the string literal became code. A script reads
     * variables by name; {@code ${…}} is substitution for plain text only.
     */
    @Test
    void aPlaceholderInsideAScriptDoesNotPasteTheValueIntoTheCode() {
        AssignVariablesData quote = new AssignVariablesData();
        quote.setName("quote");
        quote.getVariableAssignments().add(new VariableAssignment("quoted", "mini: \"${text}\""));
        WorkflowData wf = new WorkflowData();
        wf.setName("quoting");
        wf.setResultFrom("quoted");
        wf.addSteps(quote);
        wf.setParams(Schema.object().prop("text", Schema.string()).require("text"));
        repository.save("quoting", wf);

        String breakout = "\" + \"x\".getClass().getName() + \"";

        assertThat(answer(tool("quoting"), Map.of("text", breakout)))
                .doesNotContain("java.lang.String");
    }

    /** The text {@code tool} answers {@code arguments} with. */
    private static String answer(Tool tool, Map<String, Object> arguments) {
        return ((ToolOutput.Completed) tool.execute(new ToolCall("call", tool.definition().name(), arguments))).text();
    }
}
