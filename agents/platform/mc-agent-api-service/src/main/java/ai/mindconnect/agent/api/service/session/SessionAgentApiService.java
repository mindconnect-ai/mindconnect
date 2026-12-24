package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.jackson.MergePatch;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The agent a session runs on: its own copy of a definition, taken when the session began. Changing the copy —
 * its model, instructions, tools or sub-agents — changes this session only; the stored agent stays as it is, and
 * the session then shows as changed in the session.
 */
public final class SessionAgentApiService {

    private final ManagementRuntime runtime;
    private final MergePatch mergePatch;

    public SessionAgentApiService(ManagementRuntime runtime, ObjectMapper json) {
        this.runtime = runtime;
        this.mergePatch = new MergePatch(json);
    }

    public AgentDefinition getAgent(SessionId sessionId) {
        runtime.sessionManagement().findSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
        return runtime.sessionManagement().findAgent(sessionId).orElseThrow(() -> new RequestRefusedException(
                RequestRefusedException.Reason.NOT_FOUND, "The session runs on no agent"));
    }

    /** {@code patch} laid over the session's copy; the next turn runs on the result. */
    public AgentDefinition changeAgent(SessionId sessionId, JsonNode patch) {
        AgentDefinition changed = mergePatch.apply(getAgent(sessionId), patch, AgentDefinition.class);
        runtime.sessionManagement().changeAgent(sessionId, changed);
        return getAgent(sessionId);
    }
}
