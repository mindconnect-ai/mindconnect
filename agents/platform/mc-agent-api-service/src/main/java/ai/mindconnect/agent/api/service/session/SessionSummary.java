package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;

/**
 * A session as the REST API answers with it: who owns it, which agent it
 * runs, where it works. Not the agent's definition — that is asked for under
 * {@code /agents} — and not the server's own paths of it: what a client may read of a
 * {@code ManagedSession}, keyed by its Java names.
 *
 * @param parentId the session that opened this one; {@code null} for a chat
 * @param parentToolCallId the call of the parent that started this session as a sub-agent's, so a client
 *                   draws the session where the call stands; {@code null} for every other session
 * @param agentId    the stored agent it runs; {@code null} for a session on a definition of its own
 * @param turnId     the turn that has not ended in the session; {@code null} when it is idle
 * @param turnStatus where that turn stands — {@code queued}, {@code running} and {@code waiting}
 *                   mean the session is busy, {@code interrupted} that it waits for an answer.
 *                   Read from the turn when the session is asked for and never stored, so a
 *                   client that opens while a turn runs sees it without having heard it begin
 * @param agentOutdated {@code null} while the stored agent is as the session took it when it began;
 *                   {@code agent_changed} when it was edited since, {@code agent_deleted} when it is gone.
 *                   The session runs on its copy either way; a new session runs on the agent as it is now
 * @param agentChangedInSession whether the session's copy was changed in the session — its model,
 *                   prompt, tools or sub-agents — since it began
 */
public record SessionSummary(String id, String userId, String parentId, String parentToolCallId, String agentId,
                             String title, String type,
                             SessionStatus status, String workingDirectory, List<String> additionalDirectories,
                             Instant createdAt,
                             String turnId, TurnStatus turnStatus, SessionAgent.Outdated agentOutdated,
                             boolean agentChangedInSession) {

    /** The session as it stands now, with the turn underway in it. */
    static SessionSummary of(ManagedSessionHandle session) {
        return of(session.getManagedSession(), session.findUnfinishedTurn().map(TurnHandle::getTurn));
    }

    /** The session with {@code running} as the turn underway in it. */
    static SessionSummary of(ManagedSession session, Optional<Turn> running) {
        return new SessionSummary(session.id().value(),
                session.userId() == null ? null : session.userId().value(),
                session.parentId().map(SessionId::value).orElse(null),
                session.metadata().get(Session.PARENT_TOOL_CALL_ID) instanceof String callId ? callId : null,
                session.agentId().map(AgentId::value).orElse(null),
                session.title().orElse(null), session.type(),
                session.status(),
                session.directories().workingDirectory().map(Path::toString).orElse(null),
                session.directories().additionalDirectories().stream().map(Path::toString).toList(), session.createdAt(),
                running.map(turn -> turn.id().value()).orElse(null),
                running.map(Turn::status).orElse(null),
                session.agent().flatMap(SessionAgent::outdated).orElse(null),
                session.agent().map(SessionAgent::changedInSession).orElse(false));
    }
}
