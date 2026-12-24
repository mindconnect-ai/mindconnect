package ai.mindconnect.agent.api.service.subagent;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/**
 * Tries an agent as a sub-agent of a chat before it is added to it: one message, answered in a session that is
 * gone afterwards. The test runs for the chat's user and in its directories, so only who may write to the chat
 * starts one.
 */
public final class SubAgentTestApiService {

    private final ManagementRuntime runtime;

    public SubAgentTestApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public SubAgentTestView test(SessionId sessionId, String agentName, String message) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("A test needs a message");
        }
        ManagedSession chat = runtime.sessionManagement().findSession(sessionId)
                .filter(session -> runtime.accessGuard().allows(runtime.scope().user(), AccessAction.WRITE,
                        AccessResource.Session.of(session.id(), session.userId())))
                .orElseThrow(RequestRefusedException::noSuchSession);
        ManagedAgent agent = runtime.agentManagement().findAgentByName(agentName)
                .orElseThrow(() -> new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND,
                        "No such agent: " + agentName));
        return SubAgentTestView.of(new SubAgentTestRunner(runtime).run(chat, agent, message.strip()));
    }
}
