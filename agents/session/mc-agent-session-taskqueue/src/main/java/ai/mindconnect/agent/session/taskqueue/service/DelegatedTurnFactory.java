package ai.mindconnect.agent.session.taskqueue.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.domain.AgentContext;
import ai.mindconnect.agent.session.api.port.out.ChildSessionFactory;

/**
 * Makes the turns a delegating tool call asks for: one per task, each in a
 * session the {@link ChildSessionFactory} opens, so the agent starts from the
 * task alone. A tool only names agent and task; who may be called and what a
 * child session takes over is the factory's policy.
 */
final class DelegatedTurnFactory {

    private final Supplier<Optional<ChildSessionFactory>> childSessionFactory;

    /** @param childSessionFactory who opens the sessions; empty where nobody offers sub-agents */
    DelegatedTurnFactory(Supplier<Optional<ChildSessionFactory>> childSessionFactory) {
        this.childSessionFactory = childSessionFactory;
    }

    /**
     * @throws IllegalArgumentException when nobody here runs other agents, or
     *         the caller may not hand one of the tasks on
     */
    List<TurnRequest> turnRequest(ToolOutput.Delegated delegated, String callId, AgentContext caller) {
        ChildSessionFactory factory = childSessionFactory.get()
                .orElseThrow(() -> new IllegalArgumentException("nothing here can run other agents"));
        return delegated.agentTask().stream().map(task -> {
            Session child = factory.open(task, caller.agent(), caller.session(), callId);
            return new TurnRequest(child.id(), List.of(new ContentPart.Text(task.task())), Map.of());
        }).toList();
    }
}
