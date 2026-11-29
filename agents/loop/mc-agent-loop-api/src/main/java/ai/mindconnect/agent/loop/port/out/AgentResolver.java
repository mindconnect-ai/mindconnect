package ai.mindconnect.agent.loop.port.out;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.AgentDefinition;

/**
 * Where agents come from: a list in code, a directory of agent files, a store.
 * Asked anew each time, so an agent written while the program runs is there
 * on the next call.
 */
@FunctionalInterface
public interface AgentResolver {

    /** Every agent there is, in the order they should be listed. */
    List<AgentDefinition> all();

    /**
     * The agent of this name, whatever its case — a model types it; empty when
     * there is none. A store that holds many agents finds one without listing
     * all of them.
     */
    default Optional<AgentDefinition> resolve(String name) {
        return all().stream().filter(agent -> agent.name().equalsIgnoreCase(name)).findFirst();
    }

    /** A fixed set of agents, kept in memory. */
    static AgentResolver of(AgentDefinition... agentDefinition) {
        List<AgentDefinition> fixed = List.of(agentDefinition);
        return () -> fixed;
    }

    /**
     * Several resolvers as one. Two agents of the same name are one agent, and
     * the resolver named first wins: put the more specific source first — a
     * project's own reviewer over the one an installation keeps.
     */
    static AgentResolver combinedResolver(List<AgentResolver> agentResolver) {
        List<AgentResolver> fixed = List.copyOf(agentResolver);
        return new AgentResolver() {
            @Override
            public List<AgentDefinition> all() {
                Map<String, AgentDefinition> byName = new LinkedHashMap<>();
                fixed.forEach(each -> each.all().forEach(
                        agent -> byName.putIfAbsent(agent.name().toLowerCase(Locale.ROOT), agent)));
                return new ArrayList<>(byName.values());
            }

            @Override
            public Optional<AgentDefinition> resolve(String name) {
                return fixed.stream().map(each -> each.resolve(name)).flatMap(Optional::stream).findFirst();
            }
        };
    }
}
