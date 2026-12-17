package ai.mindconnect.agent.management.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * How a session holds its agent: the definition it took when it began, and a mark of what it took
 * ({@link ManagedSession#AGENT_DIGEST}) — what tells whether the stored agent changed since and whether
 * the session changed its copy. The mark is a digest of the definition rather than the agent's version:
 * the version counts changes of the agent's group, icon and status too, and a store rewritten outside
 * the agent management does not count at all, while the digest changes exactly when what a turn runs on
 * does.
 */
final class AgentPin {

    private final SessionRepository sessionRepository;
    private final AgentRepository agentRepository;
    /**
     * A form of its own, without the runtime's modules: the digest must not change when the runtime's JSON
     * is configured otherwise, or every session would read as outdated. Where the agent came from and the
     * file it was read from are left out: a turn runs alike on it wherever it came from, and the agents
     * marked before either was kept stay marked as they were.
     */
    private final ObjectMapper canonical = new JsonMapperFactory(List.of()).builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .addMixIn(AgentDefinition.class, WithoutSource.class)
            .build();

    @JsonIgnoreProperties({"source", "file"})
    private interface WithoutSource {
    }

    AgentPin(SessionRepository sessionRepository, AgentRepository agentRepository) {
        this.sessionRepository = sessionRepository;
        this.agentRepository = agentRepository;
    }

    /** The session on the stored agent as the agent is now, marked with it. */
    Session pinned(Session session, ManagedAgent agent) {
        return session.withAgent(agent.definition())
                .withMetadata(ManagedSession.AGENT_ID, agent.id().value())
                .withMetadata(ManagedSession.AGENT_DIGEST, digest(agent.definition()))
                .withoutMetadata(ManagedSession.AGENT);
    }

    /**
     * A session stored before sessions kept their agent, as it is kept now: one that followed its
     * stored agent takes the agent's definition as it is now, one with a copy of its own keeps it; both
     * are marked with the agent as it is now. Empty for a session that needs nothing; a session whose
     * agent is gone only loses the old entry and keeps what it last ran on.
     */
    Optional<Session> upToDate(Session session) {
        Optional<AgentId> origin = agentId(session);
        boolean following = ManagedSession.REF.equals(session.metadata().get(ManagedSession.AGENT));
        boolean marked = session.metadata().containsKey(ManagedSession.AGENT_DIGEST);
        if (origin.isEmpty() || marked && !following) {
            return Optional.empty();
        }
        Optional<ManagedAgent> agent = agentRepository.findById(origin.get());
        if (agent.isEmpty()) {
            return following ? Optional.of(session.withoutMetadata(ManagedSession.AGENT)) : Optional.empty();
        }
        return Optional.of(following ? pinned(session, agent.get())
                : session.withMetadata(ManagedSession.AGENT_DIGEST, digest(agent.get().definition())));
    }

    /** {@link #upToDate}, kept: the session as the repository holds it afterwards. */
    Session kept(Session session) {
        return upToDate(session)
                .flatMap(changed -> sessionRepository.update(session.id(), stored -> upToDate(stored).orElse(stored)))
                .orElse(session);
    }

    /**
     * The session's agent and how it stands against the stored agent it was taken from. A session not
     * marked yet reads as {@link #upToDate} will make it.
     *
     * @param agents the stored agents by id, read once per list where a list asks
     */
    Optional<SessionAgent> agentOf(Session session, Function<AgentId, Optional<ManagedAgent>> agents) {
        if (session.agent() == null) {
            return Optional.empty();
        }
        Optional<AgentId> origin = agentId(session);
        Optional<ManagedAgent> agent = origin.flatMap(agents);
        String mark = session.metadata().get(ManagedSession.AGENT_DIGEST) instanceof String stored ? stored : null;
        boolean following = ManagedSession.REF.equals(session.metadata().get(ManagedSession.AGENT));
        String current = agent.map(stored -> digest(stored.definition())).orElse(null);
        if (current != null && (mark == null || following)) {
            mark = current;
        }
        AgentDefinition runsOn = following && agent.isPresent() ? agent.get().definition() : session.agent();
        Optional<SessionAgent.Outdated> outdated = Optional.empty();
        if (origin.isPresent() && agent.isEmpty()) {
            outdated = Optional.of(SessionAgent.Outdated.AGENT_DELETED);
        } else if (current != null && !current.equals(mark)) {
            outdated = Optional.of(SessionAgent.Outdated.AGENT_CHANGED);
        }
        return Optional.of(new SessionAgent(runsOn, mark != null && !mark.equals(digest(runsOn)), outdated));
    }

    /** The mark of a definition: the same for two definitions a turn runs alike on, however they were kept. */
    String digest(AgentDefinition definition) {
        try {
            byte[] written = canonical.writeValueAsString(definition).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(written));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Agent " + definition.name() + " cannot be marked", e);
        }
    }

    private static Optional<AgentId> agentId(Session session) {
        return session.metadata().get(ManagedSession.AGENT_ID) instanceof String id && !id.isBlank()
                ? Optional.of(AgentId.of(id)) : Optional.empty();
    }

    /** The session as management hands it out: with this status and the agent it is pinned to. */
    ManagedSession managed(Session session, SessionStatus status,
                                   Function<AgentId, Optional<ManagedAgent>> agents) {
        return new ManagedSession(
                session.id(),
                session.userId(),
                session.parentId(),
                agentOf(session, agents),
                session.metadata().get(ManagedSession.TITLE) instanceof String title ? Optional.of(title)
                        : Optional.empty(),
                session.metadata().get(ManagedSession.TYPE) instanceof String type ? type : ManagedSession.CHAT,
                status,
                session.directories(),
                session.createdAt(),
                session.metadata());
    }
}
