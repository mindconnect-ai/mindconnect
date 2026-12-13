package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.scope.Scope;

import java.util.Optional;

/**
 * Chat UI: the runtime as the chat reaches it — sessions, agents and a chat as a handle in the scope of the calling
 * thread, a chat as the system of that namespace holds it for its stream, and working memory.
 */
public record ChatRuntime(ManagementRuntime runtime, Optional<MemoryInspection> memoryInspection) {

    public static ChatRuntime of(ManagementRuntime runtime) {
        return new ChatRuntime(runtime, runtime.find(MemoryInspection.class));
    }

    public ScopedManagement management() {
        return runtime.current();
    }

    public SessionManagement sessionManagement() {
        return management().sessionManagement();
    }

    public AgentManagement agentManagement() {
        return management().agentManagement();
    }

    public ManagedSessionHandle openChat(SessionId chat) {
        return management().openExistingSession(chat)
                .orElseThrow(() -> new IllegalStateException("There is no chat " + chat.value()));
    }

    public Optional<ManagedSessionHandle> openChatAsSystem(SessionId chat) {
        return runtime.in(Scope.of(management().scope().namespace())).openExistingSession(chat);
    }
}
