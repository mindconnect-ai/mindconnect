package ai.mindconnect.agent.loop.tool;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * The tools an agent's bindings make of the tools there are: a binding that shows a tool under
 * another name, fixes or requires its parameters or describes it in its own words answers its name
 * with that tool so wrapped ({@link #bind}); every other name it leaves to the resolvers behind it.
 * The tool registry of an installation wraps its tools the same way, and the builders of the loop
 * and the session wrap the tools handed to them with it.
 */
public final class BoundToolResolver implements ToolResolver {

    private final List<ToolBinding> bindings;
    private final ToolResolver toolResolver;

    private BoundToolResolver(List<ToolBinding> bindings, ToolResolver toolResolver) {
        this.bindings = bindings;
        this.toolResolver = toolResolver;
    }

    /**
     * The tools {@code bindings} make of the tools of {@code toolResolver}: only the names of the bindings
     * that shape their tool; put it ahead of the resolvers whose tools it wraps, so its tool wins a name it
     * shares with them.
     */
    public static ToolResolver of(List<ToolBinding> bindings, ToolResolver toolResolver) {
        return new BoundToolResolver(bindings.stream().filter(BoundToolResolver::shapes).toList(), toolResolver);
    }

    /**
     * {@code tool} as {@code binding} shapes it: its own description innermost, then its name, the
     * parameters it requires and, outermost, the ones it fixes, so that a fixed parameter is named as
     * the tool behind the binding names it and is set over whatever the model passed.
     */
    public static Tool bind(ToolBinding binding, Tool tool) {
        return PinnedParamsTool.wrap(binding,
                RequiredParamsTool.wrap(binding,
                        AliasTool.wrap(binding,
                                DescribedTool.withDescription(tool, binding.description().orElse(null)))));
    }

    /**
     * Fails when a binding of {@code agent} that shapes its tool is not answered by {@code toolResolver},
     * the agent's tools with what its bindings make of them: what the binding says would be lost without a word.
     *
     * @param where what the tools of {@code toolResolver} are, for the message: {@code "the tools of the runtime"}
     * @throws IllegalStateException naming the binding, the tool it shapes and the tools there are
     */
    public static void requireTools(AgentDefinition agent, ToolResolver toolResolver, String where) {
        for (ToolBinding binding : agent.tools()) {
            if (shapes(binding) && toolResolver.resolve(binding.name()).isEmpty()) {
                throw new IllegalStateException("The binding '" + binding.name() + "' of the agent '" + agent.name()
                        + "' shapes the tool '" + AliasTool.registryName(binding) + "', which is not among " + where
                        + ": " + toolResolver.toolDefinitions().stream().map(ToolDefinition::name).toList()
                        + ". Hand the tool to the builder, or bind it by its name alone");
            }
        }
    }

    /** Whether the binding changes its tool: another name, fixed or required parameters, a description of its own. */
    private static boolean shapes(ToolBinding binding) {
        return binding.tool().isPresent() || !binding.fixedParameters().isEmpty()
                || !binding.requiredParameters().isEmpty()
                || binding.description().filter(description -> !description.isBlank()).isPresent();
    }

    @Override
    public List<ToolDefinition> toolDefinitions() {
        return bindings.stream().map(binding -> resolve(binding.name())).flatMap(Optional::stream)
                .map(Tool::definition).toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return bindings.stream().filter(binding -> binding.name().equals(name)).findFirst()
                .flatMap(binding -> toolResolver.resolve(AliasTool.registryName(binding)).map(tool -> bind(binding, tool)));
    }
}
