package ai.mindconnect.agent.loop.port.out;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolCall;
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

    /**
     * Whether this call has to wait for a person to allow it before it runs.
     * Here because which tools a turn may use without asking is a policy over
     * the tools it is given, and so travels with them; the executor asks it
     * before it runs a call and holds the call back as an interruption of
     * kind {@code tool_approval}.
     */
    default boolean needsApproval(ToolCall call) {
        return false;
    }

    /**
     * These tools as far as {@code agent} names them: the tools an agent's
     * definition binds, out of the ones the program has. Said once for every
     * agent, instead of each picking its tools by hand.
     */
    default ToolResolver narrowedTo(AgentDefinition agent) {
        ToolResolver all = this;
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinition() {
                return all.toolDefinition().stream().filter(tool -> agent.uses(tool.name())).toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return agent.uses(name) ? all.resolve(name) : Optional.empty();
            }

            @Override
            public String instructions() {
                return all.instructions();
            }

            @Override
            public boolean needsApproval(ToolCall call) {
                return all.needsApproval(call);
            }
        };
    }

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

    /**
     * Several resolvers as one: every tool of each, by name the first that
     * knows it — which also decides whether a call of it needs approval — and
     * the instructions of all.
     */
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

            @Override
            public boolean needsApproval(ToolCall call) {
                return fixed.stream().filter(each -> each.resolve(call.toolName()).isPresent()).findFirst()
                        .map(each -> each.needsApproval(call)).orElse(false);
            }

            @Override
            public String instructions() {
                return fixed.stream().map(ToolResolver::instructions).filter(text -> !text.isBlank())
                        .collect(Collectors.joining("\n\n"));
            }
        };
    }
}
