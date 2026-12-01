package ai.mindconnect.agent.loop.port.out;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.common.assembly.CloseableGroup;

/**
 * The tools of one turn: what there is, and the tool a call names. Bound to
 * its turn when it is made, as a {@link TurnJournal} is — whoever runs the
 * loop decides which tools there are, for which user and in which directory,
 * and hands the loop a resolver that already knows.
 */
public interface ToolResolver {

    /** The tools there are, asked anew for every model call. */
    List<ToolDefinition> toolDefinitions();

    /** The tool a call names; empty when there is none of that name. */
    Optional<Tool> resolve(String name);

    /** A fixed set of tools. */
    static ToolResolver of(Tool... tools) {
        return of(List.of(tools));
    }

    /** A fixed set of tools. */
    static ToolResolver of(List<Tool> tools) {
        List<Tool> fixed = List.copyOf(tools);
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                return fixed.stream().map(Tool::definition).toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return fixed.stream().filter(tool -> tool.definition().name().equals(name)).findFirst();
            }
        };
    }

    /**
     * Several resolvers as one: every tool of each, by name the first that
     * knows it. The offer follows the same rule, so a name two parts know is
     * offered once, with the definition of the tool a call of it reaches. Two
     * parts knowing a name is not an error: the tools of an MCP server are only
     * known once it is connected.
     *
     * <p>It is {@link AutoCloseable}: closing it closes every part that can be
     * closed, in their order, each even when an earlier one failed; the first
     * failure is thrown, the others are added to it as suppressed.
     */
    static ToolResolver combined(ToolResolver... resolvers) {
        return combined(List.of(resolvers));
    }

    /** As {@link #combined(ToolResolver...)}, for resolvers gathered at run time. */
    static ToolResolver combined(List<ToolResolver> resolvers) {
        List<ToolResolver> parts = List.copyOf(resolvers);
        final class Combined implements ToolResolver, AutoCloseable {

            @Override
            public List<ToolDefinition> toolDefinitions() {
                Set<String> offered = new HashSet<>();
                return parts.stream()
                        .flatMap(each -> each.toolDefinitions().stream())
                        .filter(definition -> offered.add(definition.name()))
                        .toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return parts.stream().map(each -> each.resolve(name)).flatMap(Optional::stream).findFirst();
            }

            @Override
            public void close() {
                // The group closes the last member first; reversed, the parts close in their own order.
                new CloseableGroup("a tool resolver", parts.stream()
                        .filter(AutoCloseable.class::isInstance).map(AutoCloseable.class::cast).toList().reversed())
                        .close();
            }
        }
        return new Combined();
    }
}
