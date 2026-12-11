package ai.mindconnect.agent.session.directory;

import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.loop.domain.FrontMatter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionSubAgentSource;

/**
 * A project's agents as files: {@code .mindconnect/agents/<name>.md} in the
 * session's working directory, the shape a couple of other coding tools
 * use, so a definition can be moved between them:
 *
 * <pre>
 * ---
 * name: verifier
 * description: Checks that a change really builds and its tests pass
 * tools: bash, file_read, grep
 * model: claude-haiku-default
 * ---
 * You verify. Run the build and the tests, then say what you ran.
 * </pre>
 *
 * <p>Everything but the body is optional; the name defaults to the file's.
 * Read anew on every call, so an edit holds from the next call on.
 *
 * <p><b>Tools are narrowed, never granted.</b> The agent gets the caller's
 * own bindings — approval and all — less what {@code disallowedTools} takes
 * away, and only what {@code tools} names when the file has that field. It
 * calls whom the caller may call. Opening someone else's repository
 * therefore cannot hand it a shell the caller was not given.
 */
final class ProjectAgentFiles implements SessionSubAgentSource {

    /** Where an agent or a skill of the session's project is said to come from. */
    static final String ORIGIN = "this project";

    @Override
    public List<AgentDefinition> subAgents(AgentDefinition caller, Session session) {
        return session.directories().workingDirectory()
                .map(working -> new DirectoryAgentResolver(working.resolve(ProjectAgentPlugin.AGENT_DIRECTORY),
                        AgentSource.PROJECT, ProjectAgentPlugin.AGENT_DIRECTORY, () -> caller.modelSettings().model()).all()
                        .stream()
                        .map(file -> narrowed(file, caller).withMetadata(SubAgentToolResolver.ORIGIN, ORIGIN))
                        .toList())
                .orElse(List.of());
    }

    /**
     * The agent as the file has it, made the caller's: its tools cut from the
     * caller's, its model and reasoning effort the caller's unless the file names them, the sub-agents
     * it may call — itself not among them — and its owner the caller's; where it came from, and from which
     * file, the file's.
     */
    static AgentDefinition narrowed(AgentDefinition file, AgentDefinition caller) {
        String model = file.modelSettings().model();
        String reasoningEffort = file.modelSettings().reasoningEffort();
        ModelSettings callers = caller.modelSettings();
        Map<String, Object> metadata = new HashMap<>();
        // Whose tools these are: a binding is resolved, and ruled on, as the caller's.
        if (caller.metadata().containsKey(AgentDefinition.AGENT_ID)) {
            metadata.put(AgentDefinition.AGENT_ID, caller.metadata().get(AgentDefinition.AGENT_ID));
        }
        return AgentDefinition.of(file.name(), model)
                .withDescription(file.description())
                .withInstructions(file.instructions())
                .withModelSettings(callers.withModel(model)
                        .withReasoningEffort(reasoningEffort != null ? reasoningEffort : callers.reasoningEffort()))
                .withToolBindings(narrowed(caller.tools(), listed(file, "tools"), listed(file, "disallowedtools")))
                .withMaxRounds(caller.maxRounds())
                .withMetadata(metadata)
                .withSource(file.source())
                .withFile(file.file())
                .withSubAgents(caller.subAgents().stream()
                        .filter(name -> !name.equalsIgnoreCase(file.name())).toList());
    }

    /** A list field of the file as it was written; empty when the file has no such field. */
    private static Optional<List<String>> listed(AgentDefinition file, String field) {
        return file.metadata().get(field) instanceof String value ? FrontMatter.listOf(value) : Optional.empty();
    }

    /**
     * @param kept the tools the file names; empty for a file without
     *             the field, which keeps the caller's own — an empty list
     *             keeps none: reading it as "no restriction" would hand the
     *             widest set to the file that asked for the narrowest
     */
    private static List<ToolBinding> narrowed(List<ToolBinding> callers, Optional<List<String>> kept,
                                              Optional<List<String>> disallowed) {
        List<ToolBinding> tools = new ArrayList<>();
        for (ToolBinding tool : callers) {
            boolean named = kept.filter(names -> namedIn(names, tool.name())).isPresent();
            if (disallowed.filter(names -> namedIn(names, tool.name())).isPresent() || (kept.isPresent() && !named)) {
                continue;
            }
            // A deferred tool waits for a tool search; one the file names by hand is offered outright.
            tools.add(new ToolBinding(tool.name(), tool.deferred() && !named, tool.metadata()));
        }
        return tools;
    }

    private static boolean namedIn(List<String> names, String tool) {
        return names.stream().anyMatch(name -> name.equalsIgnoreCase(tool));
    }
}
