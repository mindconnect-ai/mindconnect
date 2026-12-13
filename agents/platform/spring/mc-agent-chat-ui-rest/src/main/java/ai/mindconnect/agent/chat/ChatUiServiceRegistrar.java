package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.ui.shared.UiServiceFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiEndpointBinding;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * Chat UI: makes every chat UI service a bean that the {@link UiServiceFactory} builds from its constructor; the
 * chat's parts behind them are the context's beans, so streams and drawers stay one each.
 */
public class ChatUiServiceRegistrar implements ImportBeanDefinitionRegistrar, BeanFactoryAware {

    static final String CHAT_UI = "ai.mindconnect.agent.chat.ui";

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
            if (type.getPackageName().startsWith(CHAT_UI + ".")) {
                RootBeanDefinition definition = new RootBeanDefinition(type);
                definition.setInstanceSupplier(() -> factory().get(type));
                registry.registerBeanDefinition(StringUtils.uncapitalize(type.getSimpleName()), definition);
            }
        }
    }

    synchronized UiServiceFactory factory() {
        if (factory == null) {
            factory = new UiServiceFactory(List.of(), Map.of(), beanFactory.getBean(PluginRegistry.class),
                    type -> Optional.ofNullable(beanFactory.getBeanProvider(type).getIfAvailable()));
        }
        return factory;
    }
}
