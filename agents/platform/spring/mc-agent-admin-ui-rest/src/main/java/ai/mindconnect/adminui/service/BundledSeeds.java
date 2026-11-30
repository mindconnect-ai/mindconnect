package ai.mindconnect.adminui.service;

import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.initialdata.SeedReader;
import ai.mindconnect.agent.skill.domain.Skill;
import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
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

/**
 * The records the classpath ships under {@code initial-data/} — in every jar,
 * the app's own and every module or extension added to it — read into the
 * types the stores save. The start-up seeding, the per-namespace seeding and
 * the Migrations screen all read through here. Agents, skills and LLM configs
 * are read by {@link SeedReader}, which the CLI shares; workflows, which only
 * this app stores, here:
 *
 * <ul>
 *   <li>{@code workflows/*.json} — a {@link WorkflowData}, by its file name without
 *       {@code .json}: workflows are stored under an id, not an in-record name.</li>
 * </ul>
 * A file that cannot be read is logged and left out. Nothing is cached: the
 * callers read seldom, and each gets fresh instances to save.
 */
public final class BundledSeeds {

    private static final Logger log = LoggerFactory.getLogger(BundledSeeds.class);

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
    private final SeedReader reader;
    /**
     * Workflows carry {@code @class} type info and legacy shapes a plain mapper
     * cannot read — same mapper the workflow stores use.
     */
    private final ObjectMapper workflowMapper;

    /** The seeds of {@code initial-data/} on the classpath. */
    public BundledSeeds(ObjectMapper objectMapper, JsonMapperFactory json) {
        this(objectMapper, CLASSPATH, json);
    }

    /**
     * @param location where the kind folders are, ending in {@code /} —
     *                 {@code classpath*:initial-data/}, or another root a test ships
     */
    public BundledSeeds(ObjectMapper objectMapper, String location, JsonMapperFactory json) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        this.location = location.endsWith("/") ? location : location + "/";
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

    private List<InitialData> entriesAt(String pattern) {
        return InitialDataPatternResolver.resolve(location + pattern);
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
