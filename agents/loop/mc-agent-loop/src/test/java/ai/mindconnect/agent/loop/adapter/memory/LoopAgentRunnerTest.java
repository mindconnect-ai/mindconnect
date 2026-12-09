package ai.mindconnect.agent.loop.adapter.memory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.service.ToolPermission;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.AgentRunner;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.agent.loop.service.DefaultAgentRound;
import ai.mindconnect.agent.loop.service.SynchronousToolExecutor;

class LoopAgentRunnerTest {

    private static final AgentDefinition RESEARCHER = AgentDefinition.builder()
            .name("researcher")
            .description("Looks things up.")
            .instructions("You research.")
            .model("any")
            .toolBindings(ToolBinding.allOf("search"))
            .maxRounds(5)
            .build();

    /** Answers with what it was told, which tools it got and what it was asked, so the test sees all three. */
    private static final ModelGateway ECHO = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(TurnMessage.assistant(prompt.instructions() + " / "
                    + prompt.tools().stream().map(ToolDefinition::name).toList() + " / "
                    + prompt.history().getLast().text() + " / " + prompt.history().size())), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    private final List<Tool> tools = List.of(tool("search"), tool("bash"));
    private final LoopAgentRunner runner = new LoopAgentRunner(AgentResolver.of(RESEARCHER),
            agent -> loop(agent.instructions(), ToolResolver.of(tools.stream()
                    .filter(tool -> agent.uses(tool.definition().name())).toList())));

    /** The plain loop the builder makes of an agent: the echo model, the agent's tools, nobody to hand a task to. */
    private static AgentLoop loop(String instructions, ToolResolver tools) {
        AgentRunner nobody = agentTask -> {
            throw new IllegalArgumentException("no sub-agents here");
        };
        return new DefaultAgentLoop(new DefaultAgentRound(ECHO, new SynchronousToolExecutor(tools, nobody, name -> ToolPermission.decide(List.of(), PermissionMode.DEFAULT, ToolBinding.of(name), () -> false)),
                () -> instructions, tools, ModelSettings.NONE, name -> name), AgentDefinition.DEFAULT_MAX_ROUNDS);
    }

    @Test
    void the_agent_runs_in_a_loop_of_its_own_from_the_task_alone_with_the_tools_it_names() {
        assertThat(runner.run(new AgentTask("researcher", "Find it.", null, false, false))).isEqualTo("You research. / [search] / Find it. / 1");
        assertThat(runner.run(new AgentTask("researcher", "Again.", null, false, false))).isEqualTo("You research. / [search] / Again. / 1");
    }

    @Test
    void an_agent_there_is_not_is_refused() {
        assertThatThrownBy(() -> runner.run(new AgentTask("lead", "Lead.", null, false, false))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("there is no agent named lead");
    }

    @Test
    void a_loop_continues_no_session() {
        assertThatThrownBy(() -> runner.run(new AgentTask("researcher", "Again.", "researcher-1", true, false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a loop keeps no sub-agent sessions to continue");
    }

    private static Tool tool(String name) {
        return Tool.of(new ToolDefinition(name, "Does " + name + ".", Map.of("type", "object")), arguments -> name);
    }
}
