package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;

import java.util.Optional;

/** Chat UI: the runtime's sessions, agents, chats as handles, turns and working memory, in the scope of the calling thread. */
public record ChatRuntime(ScopedManagement management, SessionService sessionService, TurnService turnService,
                          Optional<MemoryInspection> memoryInspection) {

    public static ChatRuntime of(ManagementRuntime runtime) {
        return new ChatRuntime(runtime.current(), runtime.get(SessionService.class), runtime.get(TurnService.class),
                runtime.find(MemoryInspection.class));
    }

    public SessionManagement sessionManagement() {
        return management.sessionManagement();
    }

    public AgentManagement agentManagement() {
        return management.agentManagement();
    }

    public ManagedSessionHandle openChat(SessionId chat) {
        return management.openExistingSession(chat)
                .orElseThrow(() -> new IllegalStateException("There is no chat " + chat.value()));
    }
}
