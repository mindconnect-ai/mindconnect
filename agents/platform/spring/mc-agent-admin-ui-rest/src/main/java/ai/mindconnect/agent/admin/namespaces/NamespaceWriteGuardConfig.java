package ai.mindconnect.agent.admin.namespaces;

import java.util.Optional;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmPriceRepository;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wraps the stores a namespace's admins own in {@link NamespaceWriteGuard}, so
 * that the role is asked at the write itself and not only at the request that
 * led to it.
 *
 * <p>It is a {@link BeanPostProcessor} because these stores are built
 * elsewhere — one auto-configuration per persistence backend, each already
 * working per namespace — and the question is the installation's, not theirs.
 * Wrapping them here keeps that knowledge in one file instead of in five
 * modules that would all have to learn what a role is.
 *
 * <p>Whether there are namespaces is decided at the write, by a
 * {@link NamespaceWriteGuard#deferred deferred} guard: this class is
 * component-scanned before the auto-configurations that define
 * {@link NamespaceService} and {@link ScopeSupplier}, so a
 * {@code @ConditionalOnBean} could never match.
 */
@Configuration(proxyBeanMethods = false)
public class NamespaceWriteGuardConfig {

    /**
     * The guard is built lazily from providers: this post-processor runs while
     * the context is still coming up, and asking for beans too early would drag
     * half the application into existence in the wrong order.
     */
    /** Who may create a namespace, as the runtime's access guard answers once the registry is there. */
    @Bean
    NamespaceCreators namespaceCreators(ObjectProvider<PluginRegistry> registry) {
        return NamespaceCreators.asking(() -> Optional.ofNullable(registry.getIfAvailable())
                .flatMap(found -> found.find(AccessGuard.class)));
    }

    @Bean
    static BeanPostProcessor namespaceWriteGuards(ObjectProvider<NamespaceService> namespaces,
                                                  ObjectProvider<ScopeSupplier> scope,
                                                  ObjectProvider<PluginRegistry> registry) {
        return new BeanPostProcessor() {
            private final NamespaceWriteGuard guard = NamespaceWriteGuard.deferred(namespaces::getIfAvailable,
                    scope::getIfAvailable, () -> Optional.ofNullable(registry.getIfAvailable())
                            .flatMap(found -> found.find(AccessGuard.class)).orElse(null));

            private NamespaceWriteGuard guard() {
                return guard;
            }

            @Override
            public Object postProcessAfterInitialization(Object bean, String name) throws BeansException {
                if (bean instanceof GuardedRepositories.ManagedAgents
                        || bean instanceof GuardedRepositories.LlmConfigs
                        || bean instanceof GuardedRepositories.LlmPrices
                        || bean instanceof GuardedRepositories.ConfigService
                        || bean instanceof GuardedRepositories.PriceService
                        || bean instanceof GuardedRepositories.Skills
                        || bean instanceof GuardedRepositories.Workflows
                        || bean instanceof GuardedRepositories.McpServers) {
                    return bean;
                }
                if (bean instanceof AgentManagement managed) {
                    return new GuardedRepositories.ManagedAgents(managed, guard());
                }
                if (bean instanceof LlmConfigRepository llmConfigRepository) {
                    return new GuardedRepositories.LlmConfigs(llmConfigRepository, guard());
                }
                if (bean instanceof LlmPriceRepository llmPriceRepository) {
                    return new GuardedRepositories.LlmPrices(llmPriceRepository, guard());
                }
                if (bean instanceof LlmConfigService llmConfigService) {
                    return new GuardedRepositories.ConfigService(llmConfigService, guard());
                }
                if (bean instanceof LlmPriceService llmPriceService) {
                    return new GuardedRepositories.PriceService(llmPriceService, guard());
                }
                if (bean instanceof SkillRepository skillRepository) {
                    return new GuardedRepositories.Skills(skillRepository, guard());
                }
                if (bean instanceof WorkflowDataRepository workflowDataRepository) {
                    return new GuardedRepositories.Workflows(workflowDataRepository, guard());
                }
                if (bean instanceof McpRegistryAdmin mcp) {
                    return new GuardedRepositories.McpServers(mcp, guard());
                }
                return bean;
            }
        };
    }
}
