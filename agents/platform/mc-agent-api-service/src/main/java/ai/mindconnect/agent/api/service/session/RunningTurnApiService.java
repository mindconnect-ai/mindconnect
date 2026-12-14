package ai.mindconnect.agent.api.service.session;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.WaitingMessage;

/**
 * What a client does with a session while a turn runs in it, one runtime call per endpoint: say something into the
 * running turn, see and take back what waits, see and answer what the turn waits for; an answer of the wrong kind is
 * a conflict. A session the runtime does not show is refused as not found.
 */
public class RunningTurnApiService {

    private final ManagementRuntime runtime;

    public RunningTurnApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public boolean steer(SessionId sessionId, String message) {
        return runtime.turnService().steer(existing(sessionId), message).isPresent();
    }

    public List<WaitingMessage> getWaitingMessages(SessionId sessionId) {
        return runtime.turnService().getWaitingMessages(existing(sessionId));
    }

    public boolean withdrawMessage(SessionId sessionId, String messageId) {
        return runtime.turnService().withdrawMessage(existing(sessionId), messageId);
    }

    public List<Interruption> openInterruptions(SessionId sessionId) {
        return runtime.turnService().getOpenInterruptions(existing(sessionId));
    }

    public AnswerDelivery answerInterruption(SessionId sessionId, String interruptionId, Map<String, Object> answer) {
        InterruptionAnswer given = InterruptionAnswer.of(interruptionId, answer);
        return refuseAnswerOfWrongKind(runtime.turnService().submitResume(existing(sessionId), List.of(given)), given);
    }

    private static AnswerDelivery refuseAnswerOfWrongKind(AnswerDelivery delivery, InterruptionAnswer answer) {
        if (!delivery.notDelivered().isEmpty()
                && delivery.notDelivered().getFirst().reason() == AnswerDelivery.NotDelivered.Reason.WRONG_KIND) {
            throw new ConflictException(ApiError.Code.WRONG_KIND, answer.decidesApproval()
                    ? "Call " + answer.interruptionId() + " asks for a reply in words, not for a decision"
                    : "Call " + answer.interruptionId() + " asks for a decision, not for a reply in words");
        }
        return delivery;
    }

    private SessionId existing(SessionId sessionId) {
        runtime.sessionManagement().findSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
        return sessionId;
    }
}
