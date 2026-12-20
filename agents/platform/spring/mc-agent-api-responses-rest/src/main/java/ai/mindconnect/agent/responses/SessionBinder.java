package ai.mindconnect.agent.responses;

import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.protocol.Session;
import ai.mindconnect.agent.protocol.runtime.AgentRuntimeBackend;
import ai.mindconnect.agent.responses.wire.CreateResponseRequest;


/**
 * Finds the session a request belongs to, and makes it run what the request
 * asked for.
 *
 * <p>A conversation in the Responses API is a session here: {@code conversation}
 * names it directly, {@code previous_response_id} by something that happened
 * in it, and neither starts a new one: one that is not found, or not the
 * caller's, is refused with {@link UnknownConversationException}.
 */
public final class SessionBinder {

    private final AgentRuntimeBackend backend;
    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;

    public SessionBinder(AgentRuntimeBackend backend, SessionManagement sessionManagement, AgentManagement agentManagement) {
        this.backend = backend;
        this.sessionManagement = sessionManagement;
        this.agentManagement = agentManagement;
    }

    public Session bind(CreateResponseRequest request, ModelResolver.Resolution resolution) {
        Session session = request.conversationId() == null && request.previousResponseId() == null
                ? backend.sessions().open(resolution.agentName())
                : existing(request);

        if (resolution.overridesModel()) {
            applyModelOverride(session, resolution);
        }
        return session;
    }

    private Session existing(CreateResponseRequest request) {
        String conversationId = request.conversationId();
        if (conversationId != null) {
            return backend.sessions().findSession(conversationId).orElseThrow(() -> new UnknownConversationException(
                    "conversation", "No conversation with id '" + conversationId + "'."));
        }
        // The response knows the session it ran in, which is what makes
        // previous_response_id enough on its own — the client never has
        // to have seen a conversation id.
        String previous = request.previousResponseId();
        return backend.responses().get(previous).flatMap(r -> backend.sessions().findSession(r.sessionId()))
                .orElseThrow(() -> new UnknownConversationException("previous_response_id",
                        "No response with id '" + previous + "'."));
    }

    /** A conversation or previous response the request names that is not there for the caller. */
    public static final class UnknownConversationException extends RuntimeException {

        private final String param;

        UnknownConversationException(String param, String message) {
            super(message);
            this.param = param;
        }

        /** The request parameter that named it: {@code conversation} or {@code previous_response_id}. */
        public String param() {
            return param;
        }
    }

    /**
     * The client named an llm-config rather than an agent: the default agent
     * answers, on that model.
     *
     * <p>The session gets a definition of its own rather than editing the
     * agent — the agent is shared, and a request must not change what it is
     * for everyone else. The agent keeps its tools, its prompt and the
     * agents it may call, and only the model moves.
     */
    private void applyModelOverride(Session session, ModelResolver.Resolution resolution) {
        AgentDefinition definition = agentManagement.findAgentByName(resolution.agentName()).orElseThrow(
                () -> new IllegalStateException("The default agent '" + resolution.agentName()
                        + "' does not exist; a request naming an llm-config has nothing to run on."))
                .definition();
        // The session keeps a definition of its own from here on: the default agent, on the model asked for.
        sessionManagement.changeAgent(SessionId.of(session.id()), definition.withModelSettings(
                ModelSettings.of(resolution.llmConfigOverride()).over(definition.modelSettings())));
    }
}
