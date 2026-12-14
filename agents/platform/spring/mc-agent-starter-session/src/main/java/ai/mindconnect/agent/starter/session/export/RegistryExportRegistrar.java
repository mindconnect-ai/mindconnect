package ai.mindconnect.agent.starter.session.export;

import java.util.List;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;

import ai.mindconnect.plugin.PluginRegistry;

/**
 * Lifts the services of the runtime's plugin registry into the application context, a bean per
 * {@link RegistryExport}: what the application's own beans inject is the runtime's. A registry knows
 * its services only once it is built, so the list is declared up front: {@link RuntimeExports} for
 * everything the session starter can name, a subclass in the starter of a type it cannot.
 *
 * <p>Registered while the configuration classes are read, as {@code @Bean} methods are: a later
 * auto-configuration's {@code @ConditionalOnBean} sees them.
 */
public abstract class RegistryExportRegistrar implements ImportBeanDefinitionRegistrar, EnvironmentAware,
        BeanFactoryAware {

    /** The attribute that marks a bean definition as an export of the registry. */
    public static final String EXPORTED = RegistryExportRegistrar.class.getName() + ".exported";

    private Environment environment;
    private BeanFactory beanFactory;

    /** What the starter exports, as the installation's properties say. */
    protected abstract List<RegistryExport> exports(Environment environment);

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    @Override
    public void registerBeanDefinitions(AnnotationMetadata importingClass, BeanDefinitionRegistry registry) {
        for (RegistryExport export : exports(environment)) {
            if (export.yields() && present(registry, export.type())
                    || export.requires() != null && !present(registry, export.requires())) {
                continue;
            }
            RootBeanDefinition definition = new RootBeanDefinition(export.type());
            definition.setInstanceSupplier(() -> export.lookup()
                    .apply(beanFactory.getBean(PluginRegistry.class)));
            definition.setDestroyMethodName(export.destroyMethod());
            definition.setRole(BeanDefinition.ROLE_SUPPORT);
            definition.setAttribute(EXPORTED, Boolean.TRUE);
            registry.registerBeanDefinition(export.name(), definition);
        }
    }

    /** Whether the application has a bean of the type of its own, without making any bean for asking. */
    private static boolean present(BeanDefinitionRegistry registry, Class<?> type) {
        return registry instanceof ListableBeanFactory listableBeanFactory && listableBeanFactory.getBeanNamesForType(type, true, false).length > 0;
    }
}
