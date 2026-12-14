package ai.mindconnect.agent.api.service.session;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.file.ReadableFileService;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.WorkingMemory;

/**
 * The sessions of the REST API, one method per endpoint: each opens the session for the caller first
 * ({@link SessionAccess#openOrRefuse}), refusing as that does, and then does what the endpoint does on the session's
 * handle. A turn and a session's events are streamed by the caller: {@link #submit} and {@link #sessionStream} hand
 * out what the stream needs once the caller may have it.
 */
public class SessionApiService {

    /** A turn the caller may run, ready for the stream that runs it. */
    public record TurnToRun(ManagedSessionHandle session, SessionTurnRequest request) {}

    private final SessionAccess sessionAccess;
    private final CallerAccess callerAccess;
    private final MessagePartService messageParts;
    private final SessionListingService listing;

    /** @param readableFiles where the files a message carries are found */
    public SessionApiService(SessionAccess sessionAccess, CallerAccess callerAccess,
                             ReadableFileService readableFiles) {
        this.sessionAccess = sessionAccess;
        this.callerAccess = callerAccess;
        this.messageParts = new MessagePartService(readableFiles);
        this.listing = new SessionListingService(callerAccess);
    }

    /**
     * A chat of {@code caller} on the stored agent the request names, in the directories it asks for, opened as the
     * caller works ({@link CallerAccess#managementOf}).
     *
     * @throws IllegalArgumentException for an agent that does not exist or a directory the caller may not have
     */
    public SessionSummary startSession(StartSessionRequest request, UserId caller) {
        ManagementRuntime management = callerAccess.managementOf(caller);
        AgentId agentId = AgentId.of(request.agentId());
        ManagedAgent agent = management.agentManagement().findAgentById(agentId)
                .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agentId.value()));
        return SessionSummary.of(management.openSession(request.sessionSpec(agent, caller)));
    }

    public SessionSummary getSession(SessionId sessionId, UserId caller) {
        return SessionSummary.of(sessionAccess.openOrRefuse(sessionId, caller, AccessAction.READ));
    }

    /** The sessions on the agent that are the caller's own, newest first. */
    public List<SessionSummary> getOwnSessions(AgentId agentId, UserId caller) {
        return listing.ownSessions(agentId, caller);
    }

    /** Newest first, as far as the caller may see other users' sessions; their own otherwise. */
    public List<SessionSummary> getEveryUsersSessions(AgentId agentId, UserId caller) {
        return listing.everyUsersSessions(agentId, caller);
    }

    public TurnToRun submit(SessionId sessionId, String message, UserId caller) {
        return new TurnToRun(sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE),
                SessionTurnRequest.text(message));
    }

    /**
     * A message with the files {@code caller} uploaded: each part the file it names, as the kind it names.
     *
     * @throws IllegalArgumentException for a part without a file, of an unknown kind, or a message without
     *                                  text and parts
     */
    public TurnToRun submitWithParts(SessionId sessionId, SubmitTurnRequest request, UserId caller) {
        ManagedSessionHandle session = sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE);
        return new TurnToRun(session,
                request.toTurnRequest(messageParts.partsOf(caller)));
    }

    /** The session to follow, once the caller may read it. */
    public ManagedSessionHandle sessionStream(SessionId sessionId, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.READ);
    }

    /** @return false where no turn runs */
    public boolean cancel(SessionId sessionId, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE).cancel().isPresent();
    }

    public List<ManagedMessage> getMessages(SessionId sessionId, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.READ).getManagedMessages();
    }

    public void deleteSession(SessionId sessionId, UserId caller) {
        sessionAccess.openOrRefuse(sessionId, caller, AccessAction.DELETE).delete();
    }

    public SessionSummary forkAsChild(SessionId sessionId, UserId caller) {
        return SessionSummary.of(sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE).forkAsChild());
    }

    /**
     * @return how many messages were deleted
     * @throws IllegalArgumentException where {@code fromSeq} lies after {@code toSeq}
     * @throws ConflictException        while a turn is under way
     */
    public int deleteMessages(SessionId sessionId, int fromSeq, int toSeq, UserId caller) {
        ManagedSessionHandle session = sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE);
        if (fromSeq > toSeq) throw new IllegalArgumentException("fromSeq must be <= toSeq");
        try {
            return session.deleteMessagesInRange(fromSeq, toSeq);
        } catch (IllegalStateException turnUnderWay) {
            throw ConflictException.unfinishedTurn(turnUnderWay);
        }
    }

    public WorkingMemory getWorkingMemory(SessionId sessionId, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.READ).getWorkingMemory();
    }

    /** @return how many messages were compressed */
    public int compressMemory(SessionId sessionId, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE).compress();
    }

    public List<Interruption> openInterruptions(SessionId sessionId, UserId caller) {
        return sessionAccess.openOrRefuse(sessionId, caller, AccessAction.READ).getOpenInterruptions();
    }

    /** @throws ConflictException for an answer of the wrong kind */
    public AnswerDelivery answerInterruption(SessionId sessionId, String interruptionId, Map<String, Object> answer,
                                             UserId caller) {
        ManagedSessionHandle session = sessionAccess.openOrRefuse(sessionId, caller, AccessAction.WRITE);
        InterruptionAnswer given = InterruptionAnswer.of(interruptionId, answer);
        return refuseAnswerOfWrongKind(session.submitResume(List.of(given)), given);
    }

    /**
     * What became of {@code answer}, unless it was refused for being of another kind than its question:
     * a reply in words to an approval, or a decision on a question in words. That question stays open.
     *
     * @return {@code delivery}: the turns that took the answer, or the answer under
     *         {@link AnswerDelivery#notDelivered()} because nothing waits under its id
     * @throws ConflictException {@link ApiError.Code#WRONG_KIND} where the question is of the other kind
     */
    private static AnswerDelivery refuseAnswerOfWrongKind(AnswerDelivery delivery, InterruptionAnswer answer) {
        if (!delivery.notDelivered().isEmpty()
                && delivery.notDelivered().getFirst().reason() == AnswerDelivery.NotDelivered.Reason.WRONG_KIND) {
            throw new ConflictException(ApiError.Code.WRONG_KIND, answer.decidesApproval()
                    ? "Call " + answer.interruptionId() + " asks for a reply in words, not for a decision"
                    : "Call " + answer.interruptionId() + " asks for a decision, not for a reply in words");
        }
        return delivery;
    }
}
