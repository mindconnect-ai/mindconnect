package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.api.service.auth.CallerSessionAccess;
import ai.mindconnect.agent.api.service.SessionCostService;
import ai.mindconnect.agent.api.service.NamespaceMemberService;
import ai.mindconnect.agent.api.service.ToolTestService;
import ai.mindconnect.agent.api.service.TaskMonitor;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.auth.Oversight;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.port.in.LlmCostService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.user.port.in.UserService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/** Admin UI: makes the services the admin screens share; optional beans are looked up at each use. */
@Configuration(proxyBeanMethods = false)
public class AdminServiceConfig {

    @Bean
    CallerSessionAccess callerSessionAccess(SessionAccess sessionAccess, CurrentCaller currentCaller) {
        return new CallerSessionAccess(sessionAccess, currentCaller);
    }

    @Bean
    SessionCostService sessionCostService(SessionService sessionService, LlmCostService llmCostService) {
        return new SessionCostService(sessionService, llmCostService);
    }

    @Bean
    ToolTestService toolTestService(ToolRegistry toolRegistry, JsonMapperFactory json) {
        return new ToolTestService(toolRegistry, json);
    }

    @Bean(destroyMethod = "shutdown")
    TaskMonitor taskMonitor(LocalTaskQueue queue, PluginRegistry registry, ObjectProvider<ScopeSupplier> scope,
                            ObjectProvider<NamespaceService> namespaces, Oversight oversight, CurrentCaller currentCaller) {
        return new TaskMonitor(queue, registry, () -> Optional.ofNullable(scope.getIfAvailable()),
                () -> Optional.ofNullable(namespaces.getIfAvailable()), oversight, currentCaller);
    }

    @Bean
    NamespaceMemberService namespaceMemberService(NamespaceService namespaceService, UserService userService,
                                      ManagementRuntime runtime, ObjectProvider<NamespaceSeeding> seeding) {
        return new NamespaceMemberService(namespaceService, userService, runtime,
                () -> Optional.ofNullable(seeding.getIfAvailable()));
    }
}
