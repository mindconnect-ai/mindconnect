package ai.mindconnect.agent.api.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Changes the directories a chat works in, for the REST API and the chat UI alike — and only where
 * users may choose them at all ({@link WorkingDirPolicy#requireChoice}). Clearing counts as a choice
 * too: it would take the chat out of its own directory.
 */
public class SessionDirectoryChange {

    private final WorkingDirPolicy workingDirPolicy;
    private final PluginRegistry registry;

    public SessionDirectoryChange(WorkingDirPolicy workingDirPolicy, PluginRegistry registry) {
        this.workingDirPolicy = workingDirPolicy;
        this.registry = registry;
    }

    /**
     * The session with its directories as changed ({@link SessionManagement#changeDirectories}).
     *
     * @throws IllegalArgumentException where choosing is switched off, or for a directory the user may not have
     */
    public ManagedSession changeDirectories(SessionId sessionId, SessionDirectories directories) {
        workingDirPolicy.requireChoice();
        return registry.get(SessionManagement.class).changeDirectories(sessionId, directories);
    }
}
