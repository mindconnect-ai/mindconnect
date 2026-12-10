package ai.mindconnect.agentrest.service;

import java.nio.file.Path;
import ai.mindconnect.agent.session.domain.SessionSpec;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Opens a session on a stored agent for a user, in the directories asked for.
 */
@Service
public class ChatOpening {

    private final PluginRegistry registry;

    public ChatOpening(PluginRegistry registry) {
        this.registry = registry;
    }

    /**
     * @param type             what kind of session it is; {@code null} for a chat
     * @param workingDirectory {@code null} for the directory the installation gives the chat
     * @throws IllegalArgumentException for an agent that does not exist or a directory the user may not have
     */
    public ManagedSession open(AgentId agent, UserId user, String type, String workingDirectory,
                               List<String> additionalDirectories) {
        SessionManagement sessionManagement = registry.get(SessionManagement.class);
        ManagedAgent stored = registry.get(AgentManagement.class).findAgent(agent)
                .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agent.value()));
        SessionSpec spec = stored.sessionSpec(user).withDirectories(new ai.mindconnect.agent.loop.domain.SessionDirectories(
                Optional.ofNullable(workingDirectory).map(Path::of),
                additionalDirectories == null ? List.of() : additionalDirectories.stream().map(Path::of).toList()));
        if (type != null) {
            spec = spec.withMetadata(ManagedSession.TYPE, type);
        }
        return sessionManagement.createSession(spec);
    }
}
