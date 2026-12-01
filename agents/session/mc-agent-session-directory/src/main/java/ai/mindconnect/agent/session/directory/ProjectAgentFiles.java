package ai.mindconnect.agent.session.directory;

import java.nio.file.InvalidPathException;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.file.DirectoryAgentResolver;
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
        if (!(session.metadata().get(Session.WORKING_DIRECTORY) instanceof String working)
                || working.isBlank()) {
            return List.of();
        }
        try {
            return new DirectoryAgentResolver(Path.of(working).resolve(ProjectAgentPlugin.AGENT_DIRECTORY)).all().stream()
                    .map(file -> narrowed(file, caller).withMetadata(SubAgentToolResolver.ORIGIN, ORIGIN))
                    .toList();
        } catch (InvalidPathException e) {
            return List.of();
        }
    }

    /**
     * The agent as the file has it, made the caller's: its tools cut from the
     * caller's, its model the caller's unless the file names one, the sub-agents
     * it may call — itself not among them — and its owner the caller's.
     */
    static AgentDefinition narrowed(AgentDefinition file, AgentDefinition caller) {
        String model = file.modelSettings().model();
        ModelSettings callers = caller.modelSettings();
        Map<String, Object> metadata = new HashMap<>();
        // Whose tools these are: a binding is resolved, and ruled on, as the caller's.
        if (caller.metadata().containsKey(AgentDefinition.AGENT_ID)) {
            metadata.put(AgentDefinition.AGENT_ID, caller.metadata().get(AgentDefinition.AGENT_ID));
        }
        return new AgentDefinition(file.name(), file.description(), file.instructions(),
                model == null ? callers : new ModelSettings(model, callers.temperature(),
                        callers.maxOutputTokens(), callers.reasoningEffort(), callers.extra()),
                narrowed(caller.tools(), listed(file, "tools"), listed(file, "disallowedtools")),
                caller.maxRounds(), metadata)
                // An agent limited to two others cannot reach a third by way of a file in the repository;
                // nor does the file's agent reach itself by its caller's list.
                .withSubAgents(caller.subAgents().stream()
                        .filter(name -> !name.equalsIgnoreCase(file.name())).toList());
    }

    /** A list field of the file as it was written; {@code null} when the file has no such field. */
    private static List<String> listed(AgentDefinition file, String field) {
        return file.metadata().get(field) instanceof String value ? FrontMatter.listOf(value) : null;
    }

    /**
     * @param kept the tools the file names; {@code null} for a file without
     *             the field, which keeps the caller's own — an empty list
     *             keeps none: reading it as "no restriction" would hand the
     *             widest set to the file that asked for the narrowest
     */
    private static List<ToolBinding> narrowed(List<ToolBinding> callers, List<String> kept, List<String> disallowed) {
        List<ToolBinding> tools = new ArrayList<>();
        for (ToolBinding tool : callers) {
            boolean named = kept != null && namedIn(kept, tool.name());
            if ((disallowed != null && namedIn(disallowed, tool.name())) || (kept != null && !named)) {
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
