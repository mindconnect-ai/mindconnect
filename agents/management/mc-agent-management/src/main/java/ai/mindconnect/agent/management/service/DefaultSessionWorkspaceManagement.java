package ai.mindconnect.agent.management.service;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.in.SessionWorkspaceManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.session.domain.WorkingMemory;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * {@link SessionWorkspaceManagement} on the runtime's working memory and its directory policy, each asked for at
 * the call: a runtime without working memory fails there, as the handle does.
 */
public final class DefaultSessionWorkspaceManagement implements SessionWorkspaceManagement {

    private final Supplier<MemoryInspection> inspection;
    private final Supplier<MemoryCompaction> compaction;
    private final Supplier<SessionManagement> sessionManagement;
    private final Supplier<SessionDirectoryPolicy> directoryPolicy;

    /** @param sessionManagement where a session is found, to ask the directory policy about it */
    private DefaultSessionWorkspaceManagement(Supplier<MemoryInspection> inspection, Supplier<MemoryCompaction> compaction,
                                              Supplier<SessionManagement> sessionManagement,
                                              Supplier<SessionDirectoryPolicy> directoryPolicy) {
        this.inspection = inspection;
        this.compaction = compaction;
        this.sessionManagement = sessionManagement;
        this.directoryPolicy = directoryPolicy;
    }

    /** Provides it on the registry's working memory, session management and directory policy. */
    public static void install(PluginRegistry registry) {
        registry.provide(SessionWorkspaceManagement.class, () -> new DefaultSessionWorkspaceManagement(
                registry.supplier(MemoryInspection.class), registry.supplier(MemoryCompaction.class),
                registry.supplier(SessionManagement.class),
                () -> registry.find(SessionDirectoryPolicy.class).orElseGet(SessionDirectoryPolicy::unrestricted)));
    }

    @Override
    public WorkingMemory getWorkingMemory(SessionId sessionId) {
        return inspection.get().inspect(sessionId);
    }

    @Override
    public int compress(SessionId sessionId) {
        return compaction.get().compact(sessionId);
    }

    @Override
    public Optional<String> findOwnDirectory(SessionId sessionId) {
        return directoryPolicy.get().ownDirectory(sessionManagement.get().getSession(sessionId));
    }
}
