package ai.mindconnect.agent.tools.workflow.step;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.WorkflowContext;
import ai.mindconnect.workflow.domain.ForEachData;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import ai.mindconnect.jackson.JsonMapperFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The agent-call step end to end through the real engine: the configurer is
 * discovered via this module's ServiceLoader file, the message resolves
 * workflow variables, and the agent's answer becomes the step result. The
 * agent runtime is faked through the {@link AgentInvokers} holder — exactly
 * the seam the host app's auto-configuration fills in production.
 */
class AgentCallStepTest {

    record Call(String agent, String message) {}

    @AfterEach
    void tearDown() {
        AgentInvokers.clear();
    }

    private static WorkflowData workflow() {
        AgentCallData call = new AgentCallData();
        call.setName("ask");
        call.setAgent("poet");
        call.setMessage("Write a poem about ${topic}");
        call.setAssignResultToVar("answer");

        WorkflowData wf = new WorkflowData();
        wf.setName("agent-call-test");
        wf.setResultFrom("answer");
        wf.addSteps(call);
        wf.declareParams("topic");
        return wf;
    }

    @Test
    void callsTheAgentWithTheResolvedMessageAndYieldsItsAnswer() {
        List<Call> calls = new ArrayList<>();
        AgentInvokers.set((agent, message, caller) -> {
            calls.add(new Call(agent, message));
            return "Roses are red";
        });

        WorkflowResult result = new WorkflowExecutorService(SpiWorkflowContextFactory.create(new JsonMapperFactory(List.of())))
                .executeWorkflow(workflow(), Map.of("topic", "spring"));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getResult()).isEqualTo("Roses are red");
        assertThat(calls).containsExactly(new Call("poet", "Write a poem about spring"));
    }

    @Test
    void failsDescriptivelyWhenNoAgentRuntimeIsAvailable() {
        WorkflowResult result = new WorkflowExecutorService(SpiWorkflowContextFactory.create(new JsonMapperFactory(List.of())))
                .executeWorkflow(workflow(), Map.of("topic", "spring"));

        assertThat(result.isError()).isTrue();
        assertThat(String.valueOf(result.getError())).contains("AgentInvoker");
    }

    @Test
    void failsDescriptivelyWhenNoAgentIsConfigured() {
        AgentInvokers.set((agent, message, caller) -> "unused");
        WorkflowData wf = workflow();
        ((AgentCallData) wf.getSteps().get(0)).setAgent(null);

        WorkflowResult result = new WorkflowExecutorService(SpiWorkflowContextFactory.create(new JsonMapperFactory(List.of())))
                .executeWorkflow(wf, Map.of("topic", "spring"));

        assertThat(result.isError()).isTrue();
        assertThat(String.valueOf(result.getError())).contains("neither agent nor agentSpec configured");
    }

    @Test
    void anInlineAgentIsCalledWithItsResolvedSpecUnderAnIdOfItsStep() {
        List<Object> inline = new ArrayList<>();
        AgentInvokers.set(new AgentInvoker() {
            @Override
            public String call(String agentName, String message, ToolCallScope caller) {
                throw new AssertionError("no stored agent is asked");
            }

            @Override
            public String callInline(Map<String, Object> spec, AgentId id, String message, ToolCallScope caller) {
                inline.addAll(List.of(spec, id, message));
                return "Roses are red";
            }
        });
        WorkflowData wf = workflow();
        AgentCallData call = (AgentCallData) wf.getSteps().get(0);
        call.setAgent(null);
        call.setAgentSpec(Map.of("name", "poet", "systemPrompt", "You write about ${topic}."));

        WorkflowResult result = new WorkflowExecutorService(SpiWorkflowContextFactory.create(new JsonMapperFactory(List.of())))
                .executeWorkflow(wf, Map.of("topic", "spring"), Map.of(WorkflowContext.STORED_WORKFLOW_ID, "wf-7"));

        assertThat(result.isSuccess()).as(String.valueOf(result.getError())).isTrue();
        assertThat(result.getResult()).isEqualTo("Roses are red");
        assertThat(inline).containsExactly(Map.of("name", "poet", "systemPrompt", "You write about spring."),
                AgentCallStep.inlineAgentId("wf-7", List.of("ask")), "Write a poem about spring");
        assertThat(((AgentId) inline.get(1)).value()).as("named after the stored id, not the workflow's name")
                .startsWith("workflow.ask.").doesNotContain("agent-call-test");
    }

    @ParameterizedTest(name = "parallel={0}")
    @ValueSource(booleans = {false, true})
    void everyIterationOfAForEachCallsTheSameInlineAgentAndAnotherStepAnother(boolean parallel) {
        List<AgentId> ids = new CopyOnWriteArrayList<>();
        AgentInvokers.set(new AgentInvoker() {
            @Override
            public String call(String agentName, String message, ToolCallScope caller) {
                throw new AssertionError("no stored agent is asked");
            }

            @Override
            public String callInline(Map<String, Object> spec, AgentId id, String message, ToolCallScope caller) {
                ids.add(id);
                return "ok";
            }
        });
        ForEachData loop = new ForEachData();
        loop.setName("loop");
        loop.setRunVar("item");
        loop.setIndexVar("i");
        loop.setLoopOver("items");
        loop.setParallel(parallel);
        loop.addSteps(inlineCall("ask"));
        WorkflowData wf = new WorkflowData();
        wf.setName("looping");
        wf.addSteps(loop, inlineCall("summarise"));

        WorkflowResult result = new WorkflowExecutorService(SpiWorkflowContextFactory.create(new JsonMapperFactory(List.of())))
                .executeWorkflow(wf, Map.of("items", List.of("a", "b", "c")),
                        Map.of(WorkflowContext.STORED_WORKFLOW_ID, "wf-7"));

        assertThat(result.isSuccess()).as(String.valueOf(result.getError())).isTrue();
        assertThat(ids).hasSize(4);
        AgentId inLoop = AgentCallStep.inlineAgentId("wf-7", List.of("loop", "ask"));
        assertThat(ids).as("one id across the iterations").filteredOn(inLoop::equals).hasSize(3);
        assertThat(ids).contains(AgentCallStep.inlineAgentId("wf-7", List.of("summarise")));
        assertThat(AgentCallStep.inlineAgentId("wf-7", List.of("summarise"))).isNotEqualTo(inLoop);
    }

    private static AgentCallData inlineCall(String name) {
        AgentCallData call = new AgentCallData();
        call.setName(name);
        call.setAgentSpec(Map.of("name", "poet"));
        call.setMessage("Write about ${item}");
        return call;
    }

    @Test
    void anInlineAgentInARunOfNoStoredWorkflowIsRefused() {
        AgentInvokers.set((agent, message, caller) -> "unused");
        WorkflowData wf = workflow();
        AgentCallData call = (AgentCallData) wf.getSteps().get(0);
        call.setAgent(null);
        call.setAgentSpec(Map.of("name", "poet"));

        WorkflowResult result = new WorkflowExecutorService(SpiWorkflowContextFactory.create(new JsonMapperFactory(List.of())))
                .executeWorkflow(wf, Map.of("topic", "spring"));

        assertThat(result.isError()).isTrue();
        assertThat(String.valueOf(result.getError())).contains("needs a stored workflow");
    }

    @Test
    void twoDifferentStepsOfWorkflowsNeverShareAnInlineAgentId() {
        // Names that slug alike, and pairs that join alike, still differ.
        assertThat(AgentCallStep.inlineAgentId("Report A", List.of("write")))
                .isNotEqualTo(AgentCallStep.inlineAgentId("report-a", List.of("write")));
        assertThat(AgentCallStep.inlineAgentId("a/b", List.of("c")))
                .isNotEqualTo(AgentCallStep.inlineAgentId("a", List.of("b", "c")));
        assertThat(AgentCallStep.inlineAgentId("wf", List.of("Write One")))
                .isNotEqualTo(AgentCallStep.inlineAgentId("wf", List.of("write-one")));
        assertThat(AgentCallStep.inlineAgentId("wf", List.of("write")))
                .as("the same in every run").isEqualTo(AgentCallStep.inlineAgentId("wf", List.of("write")));
        assertThat(AgentCallStep.inlineAgentId("wf", List.of("x".repeat(500))).value()).hasSizeLessThanOrEqualTo(128);
    }
}
