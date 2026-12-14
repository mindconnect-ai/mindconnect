package ai.mindconnect.agent.api.service.session;

import java.util.List;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.port.in.TurnHandle;

/**
 * The sessions on an agent as a caller lists them, newest first, each with the turn underway in it — what a list
 * shows as busy or waiting. One opening per session, as the runtime lists sessions without their turns.
 */
final class SessionListingService {

    private final CallerAccess callerAccess;

    SessionListingService(CallerAccess callerAccess) {
        this.callerAccess = callerAccess;
    }

    /** The caller's own. */
    List<SessionSummary> ownSessions(AgentId agentId, UserId caller) {
        ManagementRuntime management = callerAccess.managementOf(caller);
        return summariesOf(management.sessionManagement().getSessions(caller, agentId), management);
    }

    /** Every user's, as far as the caller may see other users' sessions; their own otherwise. */
    List<SessionSummary> everyUsersSessions(AgentId agentId, UserId caller) {
        if (!callerAccess.maySeeOtherUsersData(caller)) return ownSessions(agentId, caller);
        ManagementRuntime management = callerAccess.managementOf(caller);
        return summariesOf(management.sessionManagement().getSessions().stream()
                .filter(session -> session.agentId().filter(agentId::equals).isPresent())
                .toList(), management);
    }

    private static List<SessionSummary> summariesOf(List<ManagedSession> sessions, ManagementRuntime management) {
        return sessions.stream()
                .map(session -> SessionSummary.of(session, management.openExistingSession(session.id())
                        .flatMap(ManagedSessionHandle::findUnfinishedTurn).map(TurnHandle::getTurn)))
                .toList();
    }
}
