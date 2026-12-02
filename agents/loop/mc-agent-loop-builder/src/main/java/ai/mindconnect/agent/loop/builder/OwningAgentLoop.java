package ai.mindconnect.agent.loop.builder;

import java.util.List;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.common.assembly.CloseableGroup;

/**
 * The loop a builder hands out: turns run in the loop it made, and closing ends what was made
 * for it — the model's runtime, the MCP connections, the tool plugins — and the tool resolvers
 * the program handed over. The loops of sub-agents share those and close nothing.
 */
final class OwningAgentLoop implements AgentLoop {

    private final AgentLoop loop;
    private final CloseableGroup owned;

    OwningAgentLoop(AgentLoop loop, CloseableGroup owned) {
        this.loop = loop;
        this.owned = owned;
    }

    @Override
    public TurnOutcome start(TurnContext turn, TurnMessage userMessage) {
        return loop.start(turn, userMessage);
    }

    @Override
    public TurnOutcome resume(TurnContext turn, List<InterruptionAnswer> answers) {
        return loop.resume(turn, answers);
    }

    @Override
    public void cancel(TurnId turnId) {
        loop.cancel(turnId);
    }

    @Override
    public void close() {
        owned.close();
    }
}
