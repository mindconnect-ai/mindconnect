package ai.mindconnect.agent.loop.tool.annotation;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * The {@link ToolMethod}s of one object as the tools a loop offers, for
 * {@code AgentLoopBuilder.toolResolver(...)} or a combination of resolvers. Everything that can be wrong
 * with a method — a parameter without a name, a type no argument has, a name two tools share — fails
 * here, when the resolver is made, and not when the model first calls the tool. Each method is read as
 * {@link MethodTool} reads it, so a method is the same tool either way.
 *
 * <pre>{@code
 * new AgentLoopBuilder().model(...).toolResolver(MethodToolResolver.of(new Clock())).build();
 * }</pre>
 */
public final class MethodToolResolver implements ToolResolver {

    private final List<MethodTool> tools;

    private MethodToolResolver(List<MethodTool> tools) {
        this.tools = List.copyOf(tools);
    }

    /**
     * The tools of every method of {@code target}'s class and its superclasses that carries
     * {@link ToolMethod}, in the order of their names.
     *
     * @throws IllegalArgumentException when no method carries {@link ToolMethod}, two tools share a name, or
     *                                  a method cannot be a tool (see {@link MethodTool})
     */
    public static MethodToolResolver of(Object target) {
        List<MethodTool> tools = new ArrayList<>();
        for (Class<?> type = target.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(ToolMethod.class) && !method.isBridge() && !method.isSynthetic()) {
                    tools.add(new MethodTool(target, method));
                }
            }
        }
        if (tools.isEmpty()) {
            throw new IllegalArgumentException(target.getClass().getSimpleName() + " has no method with @ToolMethod");
        }
        Set<String> names = new HashSet<>();
        for (MethodTool each : tools) {
            if (!names.add(each.definition().name())) {
                throw new IllegalArgumentException(target.getClass().getSimpleName() + " has two tools named "
                        + each.definition().name());
            }
        }
        tools.sort(Comparator.comparing(each -> each.definition().name()));
        return new MethodToolResolver(tools);
    }

    @Override
    public List<ToolDefinition> toolDefinitions() {
        return tools.stream().map(Tool::definition).toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return tools.stream().filter(each -> each.definition().name().equals(name)).<Tool>map(each -> each).findFirst();
    }
}
