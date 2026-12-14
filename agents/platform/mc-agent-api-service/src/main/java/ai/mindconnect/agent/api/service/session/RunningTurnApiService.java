package ai.mindconnect.agent.api.service.session;

import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.session.domain.WaitingMessage;

/**
 * What a client does with a session while a turn runs in it, one method per endpoint of the REST API: say something
 * into the running turn, see and take back what waits to be taken up. Each opens the session for the caller first
 * ({@link SessionAccess#openOrRefuse}) and refuses as that does.
 */
public class RunningTurnApiService {

    private final SessionAccess sessionAccess;

    public RunningTurnApiService(SessionAccess sessionAccess) {
        this.sessionAccess = sessionAccess;
    }

    /** @return whether a running turn took it; nothing happened where none runs */
    public boolean steer(SessionId sessionId, String message, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE).steer(message).isPresent();
    }

    public List<WaitingMessage> getWaitingMessages(SessionId sessionId, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.READ).getWaitingMessages();
    }

    /** @return false where it was taken up or started already, or is not known */
    public boolean withdrawMessage(SessionId sessionId, String messageId, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE).withdrawMessage(messageId);
    }
}
