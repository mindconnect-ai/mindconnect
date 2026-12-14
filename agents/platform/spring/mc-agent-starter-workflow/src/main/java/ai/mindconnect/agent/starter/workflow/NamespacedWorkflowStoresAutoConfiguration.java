package ai.mindconnect.agent.starter.workflow;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.namespace.access.check.ReadCheckedWorkflowRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Workflows live in a namespace like everything else of the agents area. The stores are the
 * runtime's, read as the caller may read them; this configuration binds a
 * run's thread to the scope of the request that started it, and runs a stored workflow where the
 * caller may use it. The steps that call the runtime's agents and tools, {@code run_workflow} of a
 * project and a store's ingestion workflow are plugins the runtime finds on the class path
 * ({@code mc-agent-management-workflow}).
 */
@AutoConfiguration(
        // The scope supplier of the condition is the session starter's, else the namespace starter's before it.
        afterName = "ai.mindconnect.agent.starter.session.SessionAutoConfiguration",
        // Its admin service and run context back off for the ones here.
        beforeName = "ai.mindconnect.workflow.admin.WorkflowAdminAutoConfiguration")
@ConditionalOnBean(ScopeSupplier.class)
public class NamespacedWorkflowStoresAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "ai.mindconnect.workflow.admin.run.RunThreadContext")
    static class AdminRuns {

        /**
         * The admin's runs resolve {@code ${env.X}} through the host's {@link EnvVarResolver} — on a
         * server the user's, the namespace's and the process's variables — like the LLM gateways do; and
         * start a stored workflow where the caller may use it ({@link AccessRunCheck}).
         */
        @Bean
        @ConditionalOnMissingBean
        ai.mindconnect.workflow.admin.service.WorkflowAdminService workflowAdminService(PluginRegistry registry,
                                                                                        JsonMapperFactory json) {
            return new ai.mindconnect.workflow.admin.service.WorkflowAdminService(
                    ReadCheckedWorkflowRepository.of(registry), registry.get(WorkflowInstanceRepository.class),
                    registry.get(EnvVarResolver.class).shared()::asMap, new AccessRunCheck(
                            () -> registry.find(AccessGuard.class),
                            () -> registry.find(ScopeSupplier.class).flatMap(scope -> scope.get().userIfAny())), json);
        }

        /**
         * A run works in the namespace of the request that started it, its thread bound to the
         * request's scope, so its tool and agent steps act for the request's user (their mail,
         * their connections), not for the workflow user, who has none.
         */
        @Bean
        @ConditionalOnMissingBean
        ai.mindconnect.workflow.admin.run.RunThreadContext workflowRunThreadContext(ScopeSupplier scope) {
            return body -> scope instanceof ThreadBoundScopeSupplier threadBound && threadBound.isBound()
                    ? threadBound.wrap(body) : body;
        }
    }
}
