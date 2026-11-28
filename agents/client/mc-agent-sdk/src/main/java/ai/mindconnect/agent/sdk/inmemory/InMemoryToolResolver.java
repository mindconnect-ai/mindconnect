package ai.mindconnect.agent.sdk.inmemory;

import java.util.List;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.runtime.api.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.api.port.out.SessionToolResolver;

/** Tools built in code and handed over as a list, the same for every session. */
public final class InMemoryToolResolver implements SessionToolResolver {

    private final ToolResolver tools;

    public InMemoryToolResolver(List<Tool> tools) {
        this.tools = ToolResolver.of(tools);
    }

    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        return tools;
    }
}
