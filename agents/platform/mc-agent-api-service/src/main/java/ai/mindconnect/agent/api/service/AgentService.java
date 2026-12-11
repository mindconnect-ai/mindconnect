package ai.mindconnect.agent.api.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The agents as the REST API and the admin screens change them: what an {@link AgentEdit} means for a stored
 * agent, and the rules every agent's tools keep. Works in the namespace of whoever calls, through the
 * registry's {@link AgentManagement}, which asks the access policy. A missing agent is {@link DomainException}
 * NOT_FOUND, a name another agent has NAME_TAKEN, an edit no agent could run with INVALID; a version that is
 * no longer the stored one is a {@link ai.mindconnect.common.StaleVersionException}.
 */
public final class AgentService {

    private final PluginRegistry registry;

    public AgentService(PluginRegistry registry) {
        this.registry = registry;
    }

    /** Every agent the caller may read, by name. */
    public List<ManagedAgent> getAgents() {
        return agents().getAgents();
    }

    public ManagedAgent getAgent(AgentId id) {
        return agents().findAgentById(id).orElseThrow(() -> DomainException.notFound("Agent", id.value()));
    }

    /** A new agent; without a model it runs on the installation's default config, and is refused where there is none. */
    public ManagedAgent create(AgentEdit edit) {
        String name = required(edit.name() == null ? "" : edit.name(), "a name");
        String model = edit.llmConfigName() != null ? required(edit.llmConfigName(), "an LLM config")
                : registry.find(DefaultModel.class).map(DefaultModel::configName).orElseThrow(() ->
                        DomainException.invalid("Name the LLM config the agent runs on: "
                                + "this installation has no default config to give it"));
        return agents().create(edited(ManagedAgent.of(AgentDefinition.of(name, model)), edit, List.of()));
    }

    /** The agent with what {@code edit} changes, against its {@link AgentEdit#version() version} if it names one. */
    public ManagedAgent update(AgentId id, AgentEdit edit) {
        return change(id, edit.version(), stored -> edited(stored, edit, tools(stored)));
    }

    /**
     * The agent with its tools as {@code change} makes them of the tools it has; the same rules as for the
     * tools of an {@link AgentEdit}.
     *
     * @param version the agent's version as read; {@code null} changes the agent as stored
     */
    public ManagedAgent changeTools(AgentId id, Long version, UnaryOperator<List<ToolBinding>> change) {
        return change(id, version, stored -> withTools(stored, change.apply(tools(stored)), tools(stored)));
    }

    /** A new agent like this one, under a name that is free. */
    public ManagedAgent copy(AgentId id) {
        return agents().copy(id);
    }

    public void delete(AgentId id) {
        agents().delete(getAgent(id).id());
    }

    private ManagedAgent change(AgentId id, Long version, UnaryOperator<ManagedAgent> change) {
        return version == null ? agents().update(id, change) : agents().update(id, version, change);
    }

    /** {@code agent} with what {@code edit} changes; {@code stored} are the tools it has, which pass unchecked. */
    private ManagedAgent edited(ManagedAgent agent, AgentEdit edit, List<ToolBinding> stored) {
        AgentDefinition definition = agent.definition();
        if (edit.name() != null) definition = definition.withName(required(edit.name(), "a name"));
        if (edit.description() != null) definition = definition.withDescription(edit.description());
        if (edit.systemPrompt() != null) definition = definition.withInstructions(edit.systemPrompt());
        // Another model, the rest of the model settings kept.
        if (edit.llmConfigName() != null) definition = definition.withModel(required(edit.llmConfigName(), "an LLM config"));
        if (edit.maxIterations() != null) {
            if (edit.maxIterations() < 1) throw DomainException.invalid("An agent needs at least one iteration");
            definition = definition.withMaxRounds(edit.maxIterations());
        }
        if (edit.maxToolResultChars() != null) {
            if (edit.maxToolResultChars() < 0) throw DomainException.invalid("maxToolResultChars cannot be negative");
            // 0 is none of its own: the default page, a later default included.
            definition = definition.withMetadata(ToolResultPlugin.MAX_RESULT_CHARS,
                    edit.maxToolResultChars() == 0 ? null : edit.maxToolResultChars());
        }
        if (edit.memory() != null) definition = definition.withMetadata(MemoryPlugin.MEMORY, memory(edit.memory()));
        if (edit.skills() != null) definition = withSkills(definition, edit.skills());
        if (edit.subAgents() != null) definition = definition.withSubAgents(edit.subAgents());
        if (edit.callable() != null) definition = AgentMetadata.withCallable(definition, edit.callable());
        if (edit.responseReviewers() != null) {
            definition = ResponseReviewPlugin.withReviewers(definition, edit.responseReviewers());
        }
        ManagedAgent edited = agent.withDefinition(definition).shownAs(
                edit.group() != null ? nonEmpty(edit.group()) : agent.group(),
                edit.icon() != null ? nonEmpty(edit.icon()) : agent.icon(),
                edit.welcomeMessage() != null ? nonEmpty(edit.welcomeMessage()) : agent.welcomeMessage());
        return edit.tools() == null ? edited : withTools(edited, AgentTool.bindings(edit.tools()), stored);
    }

    private static String required(String value, String what) {
        if (value.isBlank()) throw DomainException.invalid("An agent needs " + what);
        return value;
    }

    private static Optional<String> nonEmpty(String value) {
        return Optional.of(value).filter(given -> !given.isEmpty());
    }

    /** Empty is none of its own: the default, a later default included. */
    private static Map<String, Object> memory(Map<String, Object> memory) {
        if (memory.isEmpty()) return null;
        try {
            MemoryPlugin.check(memory);
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid("Invalid memory config: " + e.getMessage());
        }
        return memory;
    }

    private static AgentDefinition withSkills(AgentDefinition definition, AgentEdit.Skills skills) {
        if (skills.mode() == null) {
            throw DomainException.invalid("Say which skills: mode ALL, NONE or SPECIFIC");
        }
        return switch (skills.mode().toUpperCase(Locale.ROOT)) {
            case AgentEdit.Skills.ALL -> definition.withEverySkill();
            case AgentEdit.Skills.NONE -> definition.withSkills(List.of());
            case AgentEdit.Skills.SPECIFIC -> definition.withSkills(skills.names() == null ? List.of() : skills.names());
            default -> throw DomainException.invalid("There is no skills mode " + skills.mode());
        };
    }

    /** The agent's tools, each with its id. */
    private static List<ToolBinding> tools(ManagedAgent agent) {
        return agent.definition().tools().stream().map(ToolBindingId::entry).toList();
    }

    /**
     * {@code agent} with these tools, each with an id, without a bare binding of a tool the session's plugins
     * offer by themselves: the name alone adds nothing, while a binding that shapes such a tool stays. A tool
     * that is not one of {@code stored} as it was may not point a path outside the namespace's directory, nor
     * take the name of another tool; what is stored so already is left alone.
     */
    private ManagedAgent withTools(ManagedAgent agent, List<ToolBinding> tools, List<ToolBinding> stored) {
        Set<String> derived = PluginTool.offeredNames(registry);
        Optional<ToolPathConfinement> confinement = registry.find(ToolPathConfinement.class);
        Set<String> names = new HashSet<>();
        List<ToolBinding> kept = new ArrayList<>();
        for (ToolBinding given : tools) {
            ToolBinding tool = ToolBindingId.entry(given);
            if (derived.contains(tool.name()) && !shaped(tool)) continue;
            boolean changed = !stored.contains(tool);
            if (changed) confinement.ifPresent(area -> requireInside(area, tool));
            if (!names.add(tool.name()) && changed && !tool.name().isBlank()) {
                throw DomainException.invalid("Two tools are named '" + tool.name() + "': give one another name");
            }
            kept.add(tool);
        }
        return agent.withDefinition(agent.definition().withToolBindings(kept));
    }

    /** A tool written by whoever edits the agent would otherwise work anywhere on the host, {@code "/"} included. */
    private static void requireInside(ToolPathConfinement confinement, ToolBinding tool) {
        List<String> outside = confinement.outside(tool);
        if (!outside.isEmpty()) {
            throw DomainException.invalid("The override " + String.join(", ", outside)
                    + " must name a directory inside this namespace's own, " + confinement.area() + ".");
        }
    }

    private static boolean shaped(ToolBinding tool) {
        return tool.description().filter(description -> !description.isBlank()).isPresent()
                || !tool.overrides().isEmpty() || tool.needsApproval() || tool.deferred()
                || tool.maxResultChars().isPresent();
    }

    private AgentManagement agents() {
        return registry.get(AgentManagement.class);
    }
}
