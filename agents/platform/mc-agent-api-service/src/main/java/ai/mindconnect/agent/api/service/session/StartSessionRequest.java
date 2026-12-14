package ai.mindconnect.agent.api.service.session;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.session.domain.SessionSpec;

/**
 * Body of {@code POST /api/sessions}. The session belongs to the authenticated
 * caller, so there is no user in it; a {@code userId} in the body is ignored.
 *
 * @param agentId        the agent the session runs
 * @param workingDirectory the directory the session works in — the file tools'
 *                       base directory, named in the prompt, inherited by
 *                       sub-agents — or {@code null} for the server's
 *                       default. Must exist on the server and lie under
 *                       {@code mindconnect.tools.working-dir-root}.
 * @param additionalDirectories further directories the session may reach by
 *                       absolute path, validated the same way; empty or
 *                       {@code null} for none.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record StartSessionRequest(String agentId, String workingDirectory, List<String> additionalDirectories) {

    /** A chat of {@code user} on {@code agent}, in the directories this request asks for. */
    public SessionSpec sessionSpec(ManagedAgent agent, UserId user) {
        List<String> additional = Optional.ofNullable(additionalDirectories).orElse(List.of());
        return agent.sessionSpec(user).withDirectories(new SessionDirectories(
                Optional.ofNullable(workingDirectory).map(Path::of), additional.stream().map(Path::of).toList()));
    }
}
