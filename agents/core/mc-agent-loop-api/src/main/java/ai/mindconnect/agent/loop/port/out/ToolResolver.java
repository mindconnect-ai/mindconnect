package ai.mindconnect.agent.loop.port.out;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.ToolDefinition;

/**
 * The tools of one turn: what there is, and the tool a call names. Bound to
 * its turn when it is made, as a {@link TurnJournal} is — whoever runs the
 * loop decides which tools there are, for which user and in which directory,
 * and hands the loop a resolver that already knows.
 */
public interface ToolResolver {

    /** The tools there are, asked anew for every model call. */
    List<ToolDefinition> tools();

    /** The tool a call names; empty when there is none of that name. */
    Optional<Tool> resolve(String name);

    /**
     * What the model should know about using these tools beyond their
     * descriptions — the skills there are to load, say — added to the
     * instructions of every model call; empty for nothing. Here and not in
     * a port of its own because a capability is tools plus, at most, such a
     * text: whoever hands over the tools hands over the text with them.
     */
    default String instructions() {
        return "";
    }

    /** A fixed set of tools. */
    static ToolResolver of(List<Tool> tools) {
        List<Tool> fixed = List.copyOf(tools);
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> tools() {
                return fixed.stream().map(Tool::definition).toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return fixed.stream().filter(tool -> tool.definition().name().equals(name)).findFirst();
            }
        };
    }

    /** Several resolvers as one: every tool of each, by name the first that knows it, and the instructions of all. */
    static ToolResolver firstOf(List<ToolResolver> resolver) {
        List<ToolResolver> fixed = List.copyOf(resolver);
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> tools() {
                return fixed.stream().flatMap(each -> each.tools().stream()).toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return fixed.stream().map(each -> each.resolve(name)).flatMap(Optional::stream).findFirst();
            }

            @Override
            public String instructions() {
                return fixed.stream().map(ToolResolver::instructions).filter(text -> !text.isBlank())
                        .collect(Collectors.joining("\n\n"));
            }
        };
    }
}
