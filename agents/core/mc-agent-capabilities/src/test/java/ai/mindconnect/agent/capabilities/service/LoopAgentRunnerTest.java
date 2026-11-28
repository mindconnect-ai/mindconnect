package ai.mindconnect.agent.capabilities.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.LlmProvider;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;

class LoopAgentRunnerTest {

    private static final AgentDefinition RESEARCHER = new AgentDefinition("researcher", "Looks things up.",
            "You research.", ModelSettings.NONE, List.of(), 5, Map.of());

    /** Answers with what it was told and asked, so the test sees both reached the agent's loop. */
    private static final LlmProvider ECHO = new LlmProvider() {
        @Override
        public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
            return LlmAnswer.of(List.of(TurnMessage.assistant(prompt.instructions() + " / "
                    + prompt.history().getLast().text() + " / " + prompt.history().size())), new Usage(1, 1));
        }

        @Override
        public void cancel(String requestId) {
        }
    };

    private final LoopAgentRunner runner = new LoopAgentRunner(AgentResolver.of(RESEARCHER),
            agent -> DefaultAgentLoop.of(ECHO, agent.instructions(), ToolResolver.of(List.of())),
            InMemoryTurnJournal::new);

    @Test
    void the_agent_runs_in_a_loop_of_its_own_from_the_task_alone() {
        assertThat(runner.run(new AgentTask("researcher", "Find it."))).isEqualTo("You research. / Find it. / 1");
        assertThat(runner.run(new AgentTask("researcher", "Again."))).isEqualTo("You research. / Again. / 1");
    }

    @Test
    void an_agent_there_is_not_is_refused() {
        assertThatThrownBy(() -> runner.run(new AgentTask("lead", "Lead."))).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("there is no agent named lead");
    }
}
