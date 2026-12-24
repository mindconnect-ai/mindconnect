package ai.mindconnect.agent.api.service.session;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * The sessions of the REST API, one runtime call per endpoint for whoever is bound on the thread; the runtime checks
 * access, and a session it does not show is refused as not found. Turns and events are streamed on the handles
 * {@link #submit} and {@link #sessionStream} hand out.
 */
public class SessionApiService {

    public record TurnToRun(ManagedSessionHandle session, SessionTurnRequest request) {}

    /** The metadata entries the runtime keeps itself; a client that set one would change the session behind its methods. */
    private static final Set<String> RUNTIME_KEYS = Set.of(ManagedSession.TITLE, ManagedSession.TYPE,
            ManagedSession.AGENT_ID, ManagedSession.AGENT_DIGEST, ManagedSession.AGENT, ManagedSession.ATTACHMENTS,
            ManagedSession.STATUS, Session.PARENT_TOOL_CALL_ID, Session.SUB_AGENT_SESSION_NAME,
            Session.SUB_AGENT_SESSION_NAMES, Session.WORKING_DIRECTORY, Session.ADDITIONAL_DIRECTORIES);

    private final ManagementRuntime runtime;
    private final MessagePartService messagePartService;
    private final SessionListingService listing;

    public SessionApiService(ManagementRuntime runtime, FileStore fileStore) {
        this.runtime = runtime;
        this.messagePartService = new MessagePartService(fileStore);
        this.listing = new SessionListingService(runtime);
    }

    public SessionSummary startSession(StartSessionRequest request) {
        AgentId agentId = AgentId.of(request.agentId());
        ManagedAgent agent = runtime.agentManagement().findAgentById(agentId)
                .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agentId.value()));
        return SessionSummary.of(runtime.openSession(request.sessionSpec(agent, runtime.scope().user())));
    }

    public SessionSummary getSession(SessionId sessionId) {
        return SessionSummary.of(runtime.sessionManagement().findSession(sessionId)
                        .orElseThrow(RequestRefusedException::noSuchSession),
                runtime.turnService().findUnfinishedTurn(sessionId));
    }

    /** The sessions directly under this one: its forks as a child and the sessions of its sub-agents. */
    public List<SessionSummary> getChildSessions(SessionId sessionId) {
        return runtime.sessionManagement().getChildSessions(existing(sessionId)).stream()
                .map(child -> SessionSummary.of(child, runtime.turnService().findUnfinishedTurn(child.id())))
                .toList();
    }

    /**
     * What clients keep about the session under keys of their own, such as the section a chat is filed in. The
     * entries the runtime keeps there itself are left out: they have endpoints of their own.
     */
    public Map<String, Object> getMetadata(SessionId sessionId) {
        return clientEntries(runtime.sessionManagement().findSession(sessionId)
                .orElseThrow(RequestRefusedException::noSuchSession));
    }

    public Map<String, Object> setMetadata(SessionId sessionId, String key, Object value) {
        if (RUNTIME_KEYS.contains(key)) {
            throw new IllegalArgumentException("\"" + key + "\" is the session's own and not set as metadata");
        }
        return clientEntries(runtime.sessionManagement().setMetadata(existing(sessionId), key, value));
    }

    private static Map<String, Object> clientEntries(ManagedSession session) {
        Map<String, Object> entries = new LinkedHashMap<>(session.metadata());
        entries.keySet().removeAll(RUNTIME_KEYS);
        return entries;
    }

    public List<SessionSummary> getOwnSessions() {
        return listing.ownSessions(runtime.scope().user());
    }

    public List<SessionSummary> getOwnSessions(AgentId agentId) {
        return listing.ownSessions(agentId, runtime.scope().user());
    }

    public List<SessionSummary> getEveryUsersSessions(AgentId agentId) {
        return listing.everyUsersSessions(agentId);
    }

    public UserId userOfPath(String pathUserId) {
        UserId caller = runtime.scope().user();
        if (caller != null && ("me".equals(pathUserId) || caller.value().equals(pathUserId))) {
            return caller;
        }
        throw new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such user");
    }

    public TurnToRun submit(SessionId sessionId, SubmitTurnRequest request) {
        ManagedSessionHandle session = open(sessionId);
        return new TurnToRun(session, request.toTurnRequest(messagePartService::partOf));
    }

    public ManagedSessionHandle sessionStream(SessionId sessionId) {
        return open(sessionId);
    }

    public boolean cancel(SessionId sessionId) {
        return runtime.turnService().cancel(existing(sessionId)).isPresent();
    }

    public List<ManagedMessage> getMessages(SessionId sessionId) {
        return runtime.sessionManagement().getMessages(existing(sessionId));
    }

    public void deleteSession(SessionId sessionId) {
        runtime.sessionManagement().delete(existing(sessionId));
    }

    public SessionSummary rename(SessionId sessionId, String title) {
        return SessionSummary.of(runtime.sessionManagement().rename(existing(sessionId), title), Optional.empty());
    }

    public SessionSummary useAgent(SessionId sessionId, AgentId agentId) {
        return SessionSummary.of(runtime.sessionManagement().useAgent(existing(sessionId), agentId), Optional.empty());
    }

    public SessionSummary fork(SessionId sessionId) {
        return SessionSummary.of(runtime.sessionManagement().fork(existing(sessionId)), Optional.empty());
    }

    public SessionSummary forkAsChild(SessionId sessionId) {
        return SessionSummary.of(runtime.sessionManagement().forkAsChild(existing(sessionId)), Optional.empty());
    }

    public int deleteMessages(SessionId sessionId, int fromSequence, int toSequence) {
        existing(sessionId);
        if (fromSequence > toSequence) throw new IllegalArgumentException("fromSequence must be <= toSequence");
        try {
            return runtime.sessionManagement().deleteMessagesInRange(sessionId, fromSequence, toSequence);
        } catch (IllegalStateException turnUnderWay) {
            throw ConflictException.unfinishedTurn(turnUnderWay);
        }
    }

    public WorkingMemory getWorkingMemory(SessionId sessionId) {
        return runtime.sessionWorkspaceManagement().getWorkingMemory(existing(sessionId));
    }

    public int compressMemory(SessionId sessionId) {
        return runtime.sessionWorkspaceManagement().compress(existing(sessionId));
    }

    private ManagedSessionHandle open(SessionId sessionId) {
        return runtime.openExistingSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
    }

    private SessionId existing(SessionId sessionId) {
        runtime.sessionManagement().findSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
        return sessionId;
    }
}
