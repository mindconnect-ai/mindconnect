package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;

import java.util.Optional;

/**
 * Chat UI: the runtime as the chat reaches it — sessions and agents in the scope of the calling thread, a chat as the
 * system of that namespace holds it for its stream.
 */
public record ChatRuntime(ManagementRuntime runtime) {

    public static ChatRuntime of(ManagementRuntime runtime) {
        return new ChatRuntime(runtime);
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

    public Optional<ManagedSessionHandle> openChatAsSystem(SessionId chat) {
        return runtime.in(Scope.system(management().scope().namespace())).openExistingSession(chat);
    }
}
