package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.ChatUi;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.util.StringUtils;

/** Chat UI: makes every chat UI service a bean of its type, the one {@link ChatUi} built, so streams and drawers stay one each. */
public class ChatUiServiceRegistrar implements ImportBeanDefinitionRegistrar, BeanFactoryAware {

    private BeanFactory beanFactory;

    @Override
    public void setBeanFactory(BeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    @Override
    public void registerBeanDefinitions(AnnotationMetadata importingClass, BeanDefinitionRegistry registry) {
        for (Class<?> type : ChatUi.uiServiceTypes()) {
            RootBeanDefinition definition = new RootBeanDefinition(type);
            definition.setInstanceSupplier(() -> uiServiceOf(type));
            registry.registerBeanDefinition(StringUtils.uncapitalize(type.getSimpleName()), definition);
        }
    }

    private Object uiServiceOf(Class<?> type) {
        return beanFactory.getBean(ChatUi.class).uiServices().stream()
                .filter(service -> service.getClass() == type)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("ChatUi builds no " + type.getName()));
    }
}
