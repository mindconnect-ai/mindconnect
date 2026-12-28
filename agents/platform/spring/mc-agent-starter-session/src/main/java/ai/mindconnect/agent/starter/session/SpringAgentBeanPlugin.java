package ai.mindconnect.agent.starter.session;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.util.ClassUtils;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.tool.annotation.MethodToolResolver;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.tool.port.out.ToolProviderSource;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Finds the Spring beans agents are made of — {@link Tool}s, beans with {@link ToolMethod} methods,
 * {@link PermissionRule}s, {@link SkillDefinition}s and {@link AgentDefinition}s — when the runtime first asks for
 * them, never while it is built, so such a bean may need the runtime itself; they stand ahead of every other source.
 */
final class SpringAgentBeanPlugin implements Plugin {

    private final ApplicationContext context;
    private final Supplier<List<ToolProvider>> tools = once(this::readTools);
    private final Supplier<List<PermissionRule>> rules = once(() -> beans(PermissionRule.class));
    private final Supplier<SkillResolver> skills = once(() ->
            SkillResolver.of(beans(SkillDefinition.class).toArray(SkillDefinition[]::new)));
    private final Supplier<AgentResolver> agents = once(() ->
            AgentResolver.of(beans(AgentDefinition.class).toArray(AgentDefinition[]::new)));

    SpringAgentBeanPlugin(ApplicationContext context) {
        this.context = context;
    }

    @Override
    public String name() {
        return "spring-agent-beans";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(ToolProviderSource.class, tools::get);
        registry.contribute(PermissionRuleSource.class, (user, directories) -> rules.get(), Ordered.FIRST);
        registry.contribute(SessionSkillResolver.class, session -> skills.get(), Ordered.FIRST);
        registry.contribute(SessionAgentResolver.class, session -> agents.get(), Ordered.FIRST);
    }

    private <T> List<T> beans(Class<T> type) {
        return context.getBeanProvider(type).orderedStream().toList();
    }

    /** The tool beans, then the tools of every bean whose class has a {@link ToolMethod}. */
    private List<ToolProvider> readTools() {
        List<ToolProvider> providers = new ArrayList<>(beans(Tool.class).stream().map(ToolProvider::of).toList());
        if (!(context.getAutowireCapableBeanFactory() instanceof ConfigurableListableBeanFactory factory)) {
            return providers;
        }
        for (String name : factory.getBeanDefinitionNames()) {
            if (factory.getBeanDefinition(name).getRole() == BeanDefinition.ROLE_INFRASTRUCTURE) {
                continue;
            }
            Class<?> type = factory.getType(name, false);
            if (type != null && hasToolMethod(ClassUtils.getUserClass(type))) {
                MethodToolResolver methodToolResolver = MethodToolResolver.of(factory.getBean(name));
                methodToolResolver.toolDefinitions().forEach(definition ->
                        providers.add(ToolProvider.of(methodToolResolver.resolve(definition.name()).orElseThrow())));
            }
        }
        return providers;
    }

    private static boolean hasToolMethod(Class<?> type) {
        for (Class<?> each = type; each != null && each != Object.class; each = each.getSuperclass()) {
            if (Arrays.stream(each.getDeclaredMethods()).anyMatch(method -> method.isAnnotationPresent(ToolMethod.class))) {
                return true;
            }
        }
        return false;
    }

    /** {@code read} once, at the first ask; the beans are singletons, as they were when read at the build. */
    private static <T> Supplier<T> once(Supplier<T> read) {
        return new Supplier<>() {
            private T value;

            @Override
            public synchronized T get() {
                if (value == null) {
                    value = read.get();
                }
                return value;
            }
        };
    }
}
