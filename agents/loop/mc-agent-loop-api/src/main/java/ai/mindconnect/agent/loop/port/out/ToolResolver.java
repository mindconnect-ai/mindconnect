package ai.mindconnect.agent.loop.port.out;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.ToolDefinition;

/**
 * The tools of one turn: what there is, and the tool a call names. Bound to
 * its turn when it is made, as a {@link TurnJournal} is — whoever runs the
 * loop decides which tools there are, for which user and in which directory,
 * and hands the loop a resolver that already knows.
 */
public interface ToolResolver {

    /** The tools there are, asked anew for every model call. */
    List<ToolDefinition> toolDefinition();

    /** The tool a call names; empty when there is none of that name. */
    Optional<Tool> resolve(String name);

    /** A fixed set of tools. */
    static ToolResolver of(Tool... tool) {
        return of(List.of(tool));
    }

    /** A fixed set of tools. */
    static ToolResolver of(List<Tool> tools) {
        List<Tool> fixed = List.copyOf(tools);
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinition() {
                return fixed.stream().map(Tool::definition).toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return fixed.stream().filter(tool -> tool.definition().name().equals(name)).findFirst();
            }
        };
    }

    /** Several resolvers as one: every tool of each, by name the first that knows it. */
    static ToolResolver firstOf(ToolResolver... resolver) {
        return firstOf(List.of(resolver));
    }

    /** As {@link #firstOf(ToolResolver...)}, for resolvers gathered at run time. */
    static ToolResolver firstOf(List<ToolResolver> resolver) {
        List<ToolResolver> fixed = List.copyOf(resolver);
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinition() {
                return fixed.stream().flatMap(each -> each.toolDefinition().stream()).toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return fixed.stream().map(each -> each.resolve(name)).flatMap(Optional::stream).findFirst();
            }
        };
    }
}
