package ai.mindconnect.agent.loop.port.out;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.loop.domain.ToolDefinition;

/**
 * Several tool resolvers as one: every tool of each, a name from the first
 * part that has it. The offer follows the same rule, so a name two parts know
 * is offered once, with the definition of the tool a call of it reaches. Two
 * parts knowing a name is not an error: the tools of an MCP server are only
 * known once it is connected.
 *
 * <p>Closing it closes every part that can be closed — the plugin registry,
 * the MCP servers — each even when an earlier one failed; the first failure
 * is thrown, the others are added to it as suppressed.
 */
public final class CompositeToolResolver implements ToolResolver, AutoCloseable {

    private final List<ToolResolver> part;

    public CompositeToolResolver(List<ToolResolver> part) {
        this.part = List.copyOf(part);
    }

    @Override
    public List<ToolDefinition> toolDefinitions() {
        Set<String> offered = new HashSet<>();
        return part.stream()
                .flatMap(each -> each.toolDefinitions().stream())
                .filter(definition -> offered.add(definition.name()))
                .toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return part.stream().map(each -> each.resolve(name)).flatMap(Optional::stream).findFirst();
    }

    @Override
    public void close() {
        RuntimeException failure = null;
        for (ToolResolver each : part) {
            if (!(each instanceof AutoCloseable closeable)) continue;
            try {
                closeable.close();
            } catch (Exception e) {
                if (failure == null) {
                    failure = new IllegalStateException("Closing a tool resolver failed", e);
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) throw failure;
    }
}
