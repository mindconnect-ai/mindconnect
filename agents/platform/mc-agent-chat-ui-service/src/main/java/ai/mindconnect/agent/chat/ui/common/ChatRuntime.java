package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;

import java.util.Optional;

/** Chat UI: the runtime's sessions, agents, turns and working memory, in the scope of the calling thread. */
public record ChatRuntime(SessionManagement sessionManagement, AgentManagement agentManagement,
                          SessionService sessionService, TurnService turnService,
                          Optional<MemoryInspection> memoryInspection) {

    public static ChatRuntime of(ManagementRuntime runtime) {
        ScopedManagement current = runtime.current();
        return new ChatRuntime(current.sessionManagement(), current.agentManagement(), runtime.get(SessionService.class),
                runtime.get(TurnService.class), runtime.find(MemoryInspection.class));
    }
}
