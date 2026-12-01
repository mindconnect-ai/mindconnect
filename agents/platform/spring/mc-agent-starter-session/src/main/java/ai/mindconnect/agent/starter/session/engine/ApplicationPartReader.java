package ai.mindconnect.agent.starter.session.engine;

import java.util.Arrays;

import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.util.ClassUtils;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.tool.annotation.MethodToolResolver;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;

/**
 * The parts of a runtime an application declares as beans, handed to the builder method of each:
 * a {@link Tool} and every {@link ToolMethod} of a bean as a registry tool
 * ({@link ManagementRuntimeBuilder#tool}), so that tool settings and permission rules apply to
 * them as to every tool of the installation; a {@link PermissionRule}; a {@link SkillDefinition}; and an
 * {@link AgentDefinition} as a sub-agent every session's agents may call by name
 * ({@link ManagementRuntimeBuilder#agent}) — code, like the configs of the properties, and so never
 * written to the agent store, where an edit in a screen would part it from its source. An application
 * without such beans gets the runtime it had.
 */
final class ApplicationPartReader {

    private final ApplicationContext context;

    ApplicationPartReader(ApplicationContext context) {
        this.context = context;
    }

    void readInto(ManagementRuntimeBuilder builder) {
        context.getBeanProvider(Tool.class).orderedStream().forEach(builder::tool);
        toolMethodBeans(builder);
        context.getBeanProvider(PermissionRule.class).orderedStream().forEach(builder::permissionRule);
        context.getBeanProvider(SkillDefinition.class).orderedStream().forEach(builder::skill);
        context.getBeanProvider(AgentDefinition.class).orderedStream().forEach(builder::agent);
    }

    /** The tools of every bean whose class has a {@link ToolMethod}, asked by type first so no other bean is made. */
    private void toolMethodBeans(ManagementRuntimeBuilder builder) {
        if (!(context.getAutowireCapableBeanFactory() instanceof ConfigurableListableBeanFactory factory)) {
            return;
        }
        for (String name : factory.getBeanDefinitionNames()) {
            if (factory.getBeanDefinition(name).getRole() == BeanDefinition.ROLE_INFRASTRUCTURE) {
                continue;
            }
            Class<?> type = factory.getType(name, false);
            if (type != null && hasToolMethod(ClassUtils.getUserClass(type))) {
                MethodToolResolver methodToolResolver = MethodToolResolver.of(factory.getBean(name));
                methodToolResolver.toolDefinitions().forEach(definition ->
                        builder.tool(methodToolResolver.resolve(definition.name()).orElseThrow()));
            }
        }
    }

    private static boolean hasToolMethod(Class<?> type) {
        for (Class<?> each = type; each != null && each != Object.class; each = each.getSuperclass()) {
            if (Arrays.stream(each.getDeclaredMethods()).anyMatch(method -> method.isAnnotationPresent(ToolMethod.class))) {
                return true;
            }
        }
        return false;
    }
}
