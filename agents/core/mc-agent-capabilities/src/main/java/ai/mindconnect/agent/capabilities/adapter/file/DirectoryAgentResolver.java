package ai.mindconnect.agent.capabilities.adapter.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.capabilities.domain.FrontMatter;
import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.capabilities.service.SubAgentToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * The agents kept as files in one directory, {@code <name>.md} each, in the
 * shape a couple of coding tools use, so a definition can be moved between
 * them:
 *
 * <pre>
 * ---
 * name: verifier
 * description: Checks that a change really builds and its tests pass
 * tools: bash, file_read, grep
 * model: claude-haiku-default
 * reasoningEffort: low
 * agents: fact-checker
 * maxRounds: 6
 * ---
 * You verify. Run the build and the tests, then say what you ran.
 * </pre>
 *
 * <p>Everything but the body is optional; the name defaults to the file's.
 * Every field of the header also stands in the agent's metadata, as written,
 * so whoever reads the agent can take what is theirs — the tools a session
 * narrows a project's agent to, say. Read anew on every call, so an edit
 * holds from the next call on; a file that cannot be read is logged and
 * skipped.
 */
public final class DirectoryAgentResolver implements AgentResolver {

    private static final Logger log = LoggerFactory.getLogger(DirectoryAgentResolver.class);

    private static final String SUFFIX = ".md";

    /** The rounds a turn may take where the file says nothing. */
    static final int DEFAULT_MAX_ROUNDS = 10;

    /** A definition longer than this is a document, not an agent. */
    private static final int MAX_BYTES = 100_000;

    private final Path directory;

    /** @param directory where the agent files are; {@code null}, absent or unreadable is no agents */
    public DirectoryAgentResolver(Path directory) {
        this.directory = directory;
    }

    /** Every agent in the directory, in file-name order. */
    @Override
    public List<AgentDefinition> all() {
        if (directory == null || !Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(SUFFIX))
                    .sorted()
                    .map(DirectoryAgentResolver::read)
                    .flatMap(Optional::stream)
                    .toList();
        } catch (IOException | RuntimeException e) {
            log.debug("Agents in {} could not be listed: {}", directory, e.toString());
            return List.of();
        }
    }

    private static Optional<AgentDefinition> read(Path file) {
        try {
            if (Files.size(file) > MAX_BYTES) {
                log.info("Agent {} is too large to read", file);
                return Optional.empty();
            }
            String fileName = file.getFileName().toString();
            return parse(fileName.substring(0, fileName.length() - SUFFIX.length()), Files.readString(file));
        } catch (IOException | RuntimeException e) {
            log.info("Agent {} could not be read: {}", file, e.toString());
            return Optional.empty();
        }
    }

    /** One agent file; empty when it has no instructions, since an agent without them has nothing to run on. */
    static Optional<AgentDefinition> parse(String fileName, String content) {
        FrontMatter.Parsed file = FrontMatter.parse(content);
        String instructions = file.body().strip();
        if (instructions.isEmpty()) {
            return Optional.empty();
        }
        String name = file.get("name", "").isBlank() ? fileName : file.get("name", "").strip();
        String model = file.get("model", "").strip();
        String reasoningEffort = file.get("reasoningeffort", "").strip();
        List<String> tool = file.list("tools");
        List<String> subAgent = file.list("agents");
        Map<String, Object> metadata = new HashMap<>(file.fields());
        if (subAgent != null) {
            metadata.put(SubAgentToolResolver.SUB_AGENTS, subAgent);
        }
        return Optional.of(new AgentDefinition(name, file.get("description", ""), instructions,
                new ModelSettings(model.isEmpty() ? null : model, null, null,
                        reasoningEffort.isEmpty() ? null : reasoningEffort, Map.of()),
                tool == null ? List.of() : tool.stream().map(ToolBinding::of).toList(),
                Integer.parseInt(file.get("maxrounds", String.valueOf(DEFAULT_MAX_ROUNDS)).strip()), metadata));
    }
}
