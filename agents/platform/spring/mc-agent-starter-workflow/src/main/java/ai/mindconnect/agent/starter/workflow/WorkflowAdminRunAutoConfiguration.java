package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.host.workflow.WorkflowAdminHost;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Workflows live in a namespace like everything else of the agents area: where the workflow admin
 * is on the class path, its service and its run context are the ones of {@link WorkflowAdminHost},
 * and the admin's own back off. The steps that call the runtime's agents and tools, {@code run_workflow} of a
 * project and a store's ingestion workflow are plugins the runtime finds on the class path
 * ({@code mc-agent-management-workflow}).
 */
@AutoConfiguration(
        // The scope supplier of the condition is the session starter's, else the namespace starter's before it.
        afterName = "ai.mindconnect.agent.starter.session.SessionAutoConfiguration",
        // Its admin service and run context back off for the ones here.
        beforeName = "ai.mindconnect.workflow.admin.WorkflowAdminAutoConfiguration")
@ConditionalOnBean(ScopeSupplier.class)
public class WorkflowAdminRunAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "ai.mindconnect.workflow.admin.WorkflowAdminAutoConfiguration")
    static class AdminRuns {

        @Bean
        @ConditionalOnMissingBean
        WorkflowAdminService workflowAdminService(PluginRegistry registry) {
            return WorkflowAdminHost.adminService(registry);
        }

        @Bean
        @ConditionalOnMissingBean
        RunThreadContext workflowRunThreadContext(ThreadBoundScopeSupplier scope) {
            return WorkflowAdminHost.runThreadContext(scope);
        }
    }
}
