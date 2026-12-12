package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.initialdata.SeedReader;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * The records the classpath ships under {@code initial-data/} — in every jar,
 * the app's own and every module or extension added to it — read into the
 * types the stores save. Workflows ({@code workflows/*.json}) are named by
 * their file name without {@code .json}: they are stored under an id, not an
 * in-record name.
 *
 * <p>A file that cannot be read is logged and left out. Nothing is cached: the
 * callers read seldom, and each gets fresh instances to save.
 */
public final class BundledSeedReader {

    private static final Logger log = LoggerFactory.getLogger(BundledSeedReader.class);

    /** Where the seeds are: every jar's {@code initial-data/}. */
    public static final String CLASSPATH = "classpath*:initial-data/";

    private static final String WORKFLOWS = "workflows/*.json";

    /** The kinds of seed, with the slug the Migrations screen and the installed-seed records use. */
    public enum Kind {
        LLM_CONFIG("llm-config"),
        AGENT("agent"),
        SKILL("skill"),
        WORKFLOW("workflow");

        private final String slug;

        Kind(String slug) {
            this.slug = slug;
        }

        public String slug() {
            return slug;
        }
    }

    /** One shipped record: its kind, its identity in the store, and the record itself. */
    public record Seed<T>(Kind kind, String name, T record) {
        public Seed {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(record, "record");
        }

        /** {@code kind:name} — the Migrations screen's id for the record. */
        public String key() {
            return kind.slug() + ":" + name;
        }
    }

    private final String location;
    /** Finds the entries of a pattern like {@code classpath*:initial-data/agents/*.json}. */
    private final Function<String, List<InitialData>> resolver;
    private final SeedReader reader;
    /** Workflows name their step types: read with the workflow stores' mapper. */
    private final ObjectMapper workflowMapper;

    /**
     * @param location where the kind folders are, ending in {@code /} —
     *                 {@link #CLASSPATH}, or another root a test ships
     * @param resolver the entries a location pattern finds, as the host's class path scanning answers
     */
    public BundledSeedReader(ObjectMapper objectMapper, String location, Function<String, List<InitialData>> resolver,
                        JsonMapperFactory json) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        this.location = location.endsWith("/") ? location : location + "/";
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.reader = new SeedReader(objectMapper, this::entriesAt);
        this.workflowMapper = WorkflowObjectMapperFactory.create(json);
    }

    /** Every seed of every kind, LLM configs first — agents refer to them. */
    public List<Seed<?>> all() {
        List<Seed<?>> all = new ArrayList<>();
        all.addAll(llmConfigs());
        all.addAll(agents());
        all.addAll(skills());
        all.addAll(workflows());
        return all;
    }

    public List<Seed<LlmConfig>> llmConfigs() {
        return reader.llmConfigs().stream()
                .map(config -> new Seed<>(Kind.LLM_CONFIG, config.name(), config)).toList();
    }

    public List<Seed<ManagedAgent>> agents() {
        return reader.agents().stream()
                .map(agent -> new Seed<>(Kind.AGENT, agent.definition().name(), agent)).toList();
    }

    public List<Seed<Skill>> skills() {
        return reader.skills().stream()
                .map(skill -> new Seed<>(Kind.SKILL, skill.name(), skill)).toList();
    }

    public List<Seed<WorkflowData>> workflows() {
        List<Seed<WorkflowData>> seeds = new ArrayList<>();
        for (InitialData entry : entriesAt(WORKFLOWS)) {
            readWorkflow(entry).ifPresent(workflow -> seeds.add(new Seed<>(Kind.WORKFLOW, entry.id(), workflow)));
        }
        return seeds;
    }

    public Optional<LlmConfig> llmConfig(String name) {
        return llmConfigs().stream().filter(seed -> seed.name().equals(name)).map(Seed::record).findFirst();
    }

    public Optional<ManagedAgent> agent(String name) {
        return agents().stream().filter(seed -> seed.name().equals(name)).map(Seed::record).findFirst();
    }

    public Optional<WorkflowData> workflow(String id) {
        for (InitialData entry : entriesAt(WORKFLOWS)) {
            if (id.equals(entry.id())) return readWorkflow(entry);
        }
        return Optional.empty();
    }

    /** The mapper the workflows are read with: diff and merge them with the same one. */
    public ObjectMapper workflowMapper() {
        return workflowMapper;
    }

    private List<InitialData> entriesAt(String pattern) {
        return resolver.apply(location + pattern);
    }

    private Optional<WorkflowData> readWorkflow(InitialData entry) {
        try (InputStream in = entry.open()) {
            return Optional.of(workflowMapper.readerFor(WorkflowData.class).<WorkflowData>readValue(in));
        } catch (Exception e) {
            log.warn("Failed to read WorkflowData from {}: {}", entry.name(), e.getMessage());
            return Optional.empty();
        }
    }
}
