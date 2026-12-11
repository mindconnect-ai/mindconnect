package ai.mindconnect.agent.loop.adapter.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentSource;
import ai.mindconnect.agent.loop.domain.FrontMatter;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.AgentResolver;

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
 * <p>Everything but the body is optional; the name defaults to the file's,
 * the model to the one the resolver is given, and a file without a model
 * where there is none to take is refused. Every field of the header also stands in the agent's metadata, as written,
 * so whoever reads the agent can take what is theirs — the tools a session
 * narrows a project's agent to, say. Read anew on every call, so an edit
 * holds from the next call on; a file that cannot be read is logged and
 * skipped.
 */
public final class DirectoryAgentResolver implements AgentResolver {

    private static final Logger log = LoggerFactory.getLogger(DirectoryAgentResolver.class);

    private static final String SUFFIX = ".md";

    /** A definition longer than this is a document, not an agent. */
    private static final int MAX_BYTES = 100_000;

    private final Path directory;
    private final AgentSource source;
    private final String shownAs;
    private final Supplier<String> defaultModel;

    /**
     * @param directory    where the agent files are; {@code null}, absent or unreadable is no agents
     * @param source       where the agents of this directory come from, as the one who chose it knows
     * @param shownAs      the directory as the agents' owner knows it, which each agent's
     *                     {@link AgentDefinition#file() file} starts with; {@code null} to name no file
     * @param defaultModel the model of an agent whose file names none, asked as the file is read;
     *                     it gives {@code null} where there is none
     */
    public DirectoryAgentResolver(Path directory, AgentSource source, String shownAs, Supplier<String> defaultModel) {
        this.directory = directory;
        this.source = Objects.requireNonNull(source, "source");
        this.shownAs = shownAs;
        this.defaultModel = Objects.requireNonNull(defaultModel, "defaultModel");
    }

    /** Every agent in the directory, in file-name order. */
    @Override
    public List<AgentDefinition> all() {
        if (directory == null || !Files.isDirectory(directory)) return List.of();
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(SUFFIX))
                    .sorted()
                    .map(this::read)
                    .flatMap(Optional::stream)
                    .toList();
        } catch (IOException | RuntimeException e) {
            log.debug("Agents in {} could not be listed: {}", directory, e.toString());
            return List.of();
        }
    }

    private Optional<AgentDefinition> read(Path file) {
        try {
            if (Files.size(file) > MAX_BYTES) {
                log.info("Agent {} is too large to read", file);
                return Optional.empty();
            }
            String fileName = file.getFileName().toString();
            return parse(fileName.substring(0, fileName.length() - SUFFIX.length()), Files.readString(file),
                    defaultModel.get()).map(agent -> agent.withSource(source)
                    .withFile(shownAs == null ? null : shownAs + "/" + fileName));
        } catch (IOException | RuntimeException e) {
            log.info("Agent {} could not be read: {}", file, e.toString());
            return Optional.empty();
        }
    }

    /**
     * One agent file; empty when it has no instructions, since an agent without them has nothing to run on.
     *
     * @param defaultModel the model when the file names none; {@code null} where there is none
     * @throws IllegalArgumentException for a file that names no model where there is no default
     */
    static Optional<AgentDefinition> parse(String fileName, String content, String defaultModel) {
        FrontMatter.Parsed file = FrontMatter.parse(content);
        String instructions = file.body().strip();
        if (instructions.isEmpty()) {
            return Optional.empty();
        }
        String name = file.get("name", "").isBlank() ? fileName : file.get("name", "").strip();
        String model = file.get("model", "").strip();
        if (model.isEmpty() && (defaultModel == null || defaultModel.isBlank())) {
            throw new IllegalArgumentException("The agent file " + fileName + SUFFIX
                    + " names no model, and there is no default model to run it on");
        }
        String reasoningEffort = file.get("reasoningeffort", "").strip();
        AgentDefinition agent = AgentDefinition.of(name, model.isEmpty() ? defaultModel : model)
                .withDescription(file.get("description", ""))
                .withInstructions(instructions)
                .withToolBindings(file.list("tools").orElse(List.of()).stream().map(ToolBinding::of).toList())
                .withMaxRounds(Integer.parseInt(
                        file.get("maxrounds", String.valueOf(AgentDefinition.DEFAULT_MAX_ROUNDS)).strip()))
                .withMetadata(file.fields());
        if (!reasoningEffort.isEmpty()) {
            agent = agent.withModelSettings(agent.modelSettings().withReasoningEffort(reasoningEffort));
        }
        return Optional.of(file.list("agents").map(agent::withSubAgents).orElse(agent));
    }
}
