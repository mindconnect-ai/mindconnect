package ai.mindconnect.agent.loop.builder;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.loop.domain.AgentDefinition;

/**
 * Says once that a tool handed to a builder with {@code tool(...)} is named by no agent, so none is
 * offered it. A loop given only instructions offers its agent every tool; an agent given as a
 * definition — in a session always so — is offered only the tools it names, and a tool nobody
 * names would be left out without a word. Public because the session builder of
 * {@code mc-agent-session-builder} warns the same way; a program uses the builders, not this.
 */
public final class UnnamedToolWarning {

    private static final Logger log = LoggerFactory.getLogger(UnnamedToolWarning.class);

    private final Supplier<List<String>> toolNames;
    private final AtomicBoolean checked = new AtomicBoolean();

    /** @param toolNames the names of the tools handed to the builder, asked at the first check */
    public UnnamedToolWarning(Supplier<List<String>> toolNames) {
        this.toolNames = toolNames;
    }

    /**
     * Checks the tools against {@code agents} the first time it is called and warns of those no
     * agent names; later calls check nothing, so a runtime warns once and not at every turn.
     *
     * @return the tools it warned of
     */
    public List<String> check(List<AgentDefinition> agents) {
        if (!checked.compareAndSet(false, true)) {
            return List.of();
        }
        List<String> unnamed = toolNames.get().stream().distinct()
                .filter(name -> agents.stream().noneMatch(agent -> names(agent, name)))
                .toList();
        if (!unnamed.isEmpty()) {
            log.warn("No agent names the tools {} handed to the builder, so none is offered them: an agent given "
                    + "as a definition is offered only the tools it names. Name them in the agent, e.g. "
                    + "agent.withTools(List.of(\"{}\"))", unnamed, String.join("\", \"", unnamed));
        }
        return unnamed;
    }

    /** Whether the agent names the tool, by its own name or as the tool behind a binding of another name. */
    private static boolean names(AgentDefinition agent, String toolName) {
        return agent.uses(toolName)
                || agent.tools().stream().anyMatch(binding -> binding.tool().filter(toolName::equals).isPresent());
    }
}
