package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.extension.ExtensionListPage;
import ai.mindconnect.agent.admin.ui.extension.ExtensionUiService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.profile.ApiTokenUiService;
import ai.mindconnect.agent.admin.ui.shell.BuildInfo;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeder;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.agent.ui.shared.UiServiceFactory;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiEndpointBinding;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Admin UI: makes every admin UI service a bean that the {@link UiServiceFactory} builds from its
 * constructor; what only Spring can make, and the LLM configs and workflows as the host hands them to its doors
 * (filtered by what the caller may read), are among the factory's values.
 */
public class AdminUiServiceRegistrar implements ImportBeanDefinitionRegistrar, BeanFactoryAware {

    static final String ADMIN_UI = "ai.mindconnect.agent.admin.ui";

    private ListableBeanFactory beanFactory;
    private UiServiceFactory factory;

    @Override
    public void setBeanFactory(BeanFactory beanFactory) {
        this.beanFactory = (ListableBeanFactory) beanFactory;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public void registerBeanDefinitions(AnnotationMetadata importingClass, BeanDefinitionRegistry registry) {
        for (UiEndpointBinding binding : ServiceLoader.load(UiEndpointBinding.class, getClass().getClassLoader())) {
            Class<?> type = binding.type();
            if (type.getPackageName().startsWith(ADMIN_UI + ".")) {
                RootBeanDefinition definition = new RootBeanDefinition(type);
                definition.setInstanceSupplier(() -> factory().get(type));
                registry.registerBeanDefinition(StringUtils.uncapitalize(type.getSimpleName()), definition);
            }
        }
    }

    synchronized UiServiceFactory factory() {
        if (factory == null) {
            factory = new UiServiceFactory(List.of(ADMIN_UI, SessionOwnership.class.getPackageName()), values(),
                    beanFactory.getBean(PluginRegistry.class),
                    type -> Optional.ofNullable(beanFactory.getBeanProvider(type).getIfAvailable()));
        }
        return factory;
    }

    private Map<Class<?>, Object> values() {
        boolean authEnabled = beanFactory.getBean(Environment.class)
                .getProperty("mindconnect.auth.enabled", Boolean.class, false);
        Map<Class<?>, Object> values = new HashMap<>(Map.of(Clock.class, Clock.systemUTC(),
                BuildInfo.class, beanFactory.getBean(BuildInfo.class),
                NamespaceOffer.class, new NamespaceOffer(beanFactory.getBean(NamespaceService.class),
                        beanFactory.getBean(HostNamespaceResolver.class), beanFactory.getBean(ScopeSupplier.class),
                        AdminUiServiceRegistrar::currentHost),
                ApiTokenUiService.class, new ApiTokenUiService(beanFactory.getBean(ApiTokenService.class),
                        Clock.systemUTC(), AdminUiServiceRegistrar::baseUrl, authEnabled),
                ExtensionUiService.class, extensionUiService()));
        for (Class<?> door : List.of(LlmConfigService.class, WorkflowDataRepository.class)) {
            Optional.ofNullable(beanFactory.getBeanProvider(door).getIfAvailable())
                    .ifPresent(exported -> values.put(door, exported));
        }
        return values;
    }

    private ExtensionUiService extensionUiService() {
        var audit = beanFactory.getBeanProvider(ExtensionAudit.class);
        var checker = beanFactory.getBeanProvider(ContributionChecker.class);
        var seeding = beanFactory.getBeanProvider(NamespaceSeeding.class);
        return new ExtensionUiService(beanFactory.getBean(ExtensionService.class),
                manifests -> new ExtensionListPage.Classpath(audit.getIfAvailable(ExtensionAudit::clean).unmanaged(),
                        Optional.ofNullable(checker.getIfAvailable()).map(check -> check.checkAll(manifests))
                                .orElse(Map.of())),
                () -> Optional.ofNullable(seeding.getIfAvailable()).flatMap(NamespaceSeeding::extensionsChanged)
                        .map(NamespaceSeeder.Report::installed).orElse(List.of()));
    }

    private static String currentHost() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getServerName() : null;
    }

    private static String baseUrl() {
        try {
            return ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        } catch (IllegalStateException outsideARequest) {
            return "https://<host>";
        }
    }
}
