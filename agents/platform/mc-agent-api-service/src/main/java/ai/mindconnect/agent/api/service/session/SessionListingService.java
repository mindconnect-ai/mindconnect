package ai.mindconnect.agent.api.service.session;

import java.util.List;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/** The sessions as the runtime lets the caller read them, newest first, each with its turn underway. */
final class SessionListingService {

    private final ManagementRuntime runtime;

    SessionListingService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    List<SessionSummary> ownSessions(UserId user) {
        return summariesOf(runtime.sessionManagement().getSessions(user));
    }

    List<SessionSummary> ownSessions(AgentId agentId, UserId user) {
        return summariesOf(runtime.sessionManagement().getSessions(user, agentId));
    }

    List<SessionSummary> everyUsersSessions(AgentId agentId) {
        return summariesOf(runtime.sessionManagement().getSessions().stream()
                .filter(session -> session.agentId().filter(agentId::equals).isPresent())
                .toList());
    }

    private List<SessionSummary> summariesOf(List<ManagedSession> sessions) {
        return sessions.stream()
                .map(session -> SessionSummary.of(session, runtime.turnService().findUnfinishedTurn(session.id())))
                .toList();
    }
}
