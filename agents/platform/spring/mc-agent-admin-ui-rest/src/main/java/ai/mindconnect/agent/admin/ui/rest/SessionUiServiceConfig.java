package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.api.service.auth.CallerSessionAccess;
import ai.mindconnect.agent.api.service.SessionCostService;
import ai.mindconnect.agent.admin.ui.session.SessionFileUiService;
import ai.mindconnect.agent.admin.ui.session.SessionTraceUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUsageUiService;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tools.todo.TodoListService;
import ai.mindconnect.agent.api.service.auth.CurrentUsers;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/** Makes the UI services of a session's dialogs — memory, traces, todos, usage, files; optional beans are looked up at each use. */
@Configuration
public class SessionUiServiceConfig {

    @Bean
    SessionUiService sessionUiService(PluginRegistry registry, TodoListService todoListService,
                                      CallerSessionAccess sessionAccess) {
        return new SessionUiService(registry, todoListService, sessionAccess);
    }

    @Bean
    SessionTraceUiService sessionTraceUiService(PluginRegistry registry,
                                                ObjectProvider<LlmCallTraceRepository> traceRepository,
                                                SessionCostService sessionCostService,
                                                CallerSessionAccess sessionAccess) {
        return new SessionTraceUiService(registry, () -> Optional.ofNullable(traceRepository.getIfAvailable()),
                sessionCostService, sessionAccess);
    }

    @Bean
    SessionUsageUiService sessionUsageUiService(PluginRegistry registry, SessionCostService sessionCostService,
                                                CallerSessionAccess sessionAccess) {
        return new SessionUsageUiService(registry, sessionCostService, sessionAccess);
    }

    /** Only the session's owner, as the chat decides it; a signed-out caller finds no session. */
    @Bean
    SessionFileUiService sessionFileUiService(PluginRegistry registry, CurrentUsers currentUsers, UserHome userHome,
                                              ObjectProvider<WorkspaceProvider> workspaces) {
        return new SessionFileUiService(new SessionOwnership(registry), currentUsers::current, userHome,
                () -> Optional.ofNullable(workspaces.getIfAvailable()));
    }
}
