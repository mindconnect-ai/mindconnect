package ai.mindconnect.namespace.access.check;

import java.util.function.Supplier;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.in.SessionWorkspaceManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The part of {@link AccessCheck} for what a user works in: the sessions on every level — the management, the
 * runtime's sessions and turns, what a session works with and the files attached to it — the users' own tools with the
 * namespace's tool settings that say which they may add, their connections and their stored files. A session is asked about as it is stored, whoever may read it; a turn as the session it runs
 * in.
 */
final class SessionAccessCheck {

    private SessionAccessCheck() {
    }

    static void install(PluginRegistry registry, Supplier<AccessGuard> guard) {
        Supplier<ScopeSupplier> scope = () -> registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local);
        Supplier<SessionGuard> sessionGuard = () -> new SessionGuard(guard.get(), session -> registry
                .find(SessionRepository.class).flatMap(sessions -> sessions.findById(session)));
        registry.decorate(SessionManagement.class, sessions -> new AccessCheckedSessionManagement(sessions,
                registry.supplier(AgentRepository.class), guard.get(), scope.get()));
        registry.decorate(SessionWorkspaceManagement.class, workspace -> new AccessCheckedSessionWorkspaceManagement(
                workspace, sessionGuard.get()));
        registry.decorate(TurnService.class, turns -> new AccessCheckedTurnService(turns, sessionGuard.get()));
        registry.decorate(SessionService.class, sessions -> new AccessCheckedSessionService(sessions,
                sessionGuard.get(), registry.supplier(AgentRepository.class), guard.get(), scope.get()));
        registry.decorate(UserToolService.class, tools -> new AccessCheckedUserToolService(tools, guard.get(),
                scope.get()));
        registry.decorate(ToolSettingsService.class, settings -> new AccessCheckedToolSettingsService(settings,
                guard.get(), scope.get()));
        registry.decorate(ConnectionService.class, connections -> new AccessCheckedConnectionService(connections,
                registry.supplier(ConnectionRepository.class), guard.get(), scope.get()));
        registry.decorate(FileStore.class, files -> new AccessCheckedFileStore(files, scope.get()));
        registry.decorate(SessionAttachmentService.class, attachmentService -> new AccessCheckedSessionAttachmentService(
                attachmentService, sessionGuard.get()));
    }
}
