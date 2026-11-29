package ai.mindconnect.agent.loop.adapter.annotation;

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

    private final List<MethodTool> tool;

    private MethodToolResolver(List<MethodTool> tool) {
        this.tool = List.copyOf(tool);
    }

    /**
     * The tools of every method of {@code target}'s class and its superclasses that carries
     * {@link ToolMethod}, in the order of their names.
     *
     * @throws IllegalArgumentException when no method carries {@link ToolMethod}, two tools share a name, or
     *                                  a method cannot be a tool (see {@link MethodTool})
     */
    public static MethodToolResolver of(Object target) {
        List<MethodTool> tool = new ArrayList<>();
        for (Class<?> type = target.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(ToolMethod.class) && !method.isBridge() && !method.isSynthetic()) {
                    tool.add(new MethodTool(target, method));
                }
            }
        }
        if (tool.isEmpty()) {
            throw new IllegalArgumentException(target.getClass().getSimpleName() + " has no method with @ToolMethod");
        }
        Set<String> name = new HashSet<>();
        for (MethodTool each : tool) {
            if (!name.add(each.definition().name())) {
                throw new IllegalArgumentException(target.getClass().getSimpleName() + " has two tools named "
                        + each.definition().name());
            }
        }
        tool.sort(Comparator.comparing(each -> each.definition().name()));
        return new MethodToolResolver(tool);
    }

    @Override
    public List<ToolDefinition> toolDefinitions() {
        return tool.stream().map(Tool::definition).toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return tool.stream().filter(each -> each.definition().name().equals(name)).<Tool>map(each -> each).findFirst();
    }
}
