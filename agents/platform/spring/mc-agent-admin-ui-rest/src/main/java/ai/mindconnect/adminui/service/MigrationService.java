package ai.mindconnect.adminui.service;

import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.initialdata.AgentFieldMapper;
import ai.mindconnect.agent.management.initialdata.FieldChange;
import ai.mindconnect.agent.skill.domain.Skill;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Computes and applies "migrations" — pending imports of bundled initial data
 * ({@code initial-data/**} in every jar on the classpath) against what is
 * currently stored.
 *
 * <p>Where {@code ai.mindconnect.adminui.InitialDataLoader} silently imports new
 * records at startup and skips differing ones, this service surfaces every
 * pending change (new <em>and</em> changed) so an admin can review the diff in
 * the Migrations tab and apply or ignore each one individually — as a whole, or
 * one field at a time (see {@link #applyField}).
 *
 * <p>An LLM config's {@code apiKey} is compared by what it resolves to, not by
 * its stored form: the store encrypts keys ({@code enc:…}) and seeds carry
 * {@code ${ENV_VAR}} placeholders, so a byte-wise diff would flag every config
 * forever. Key values are never shown in the diff, only whether they differ.
 *
 * <p>A skill is only ever NEW: a stored skill is prose somebody rewrote for
 * their own house, and the shipped wording has no claim on it, so it is never
 * compared. Listing a missing one is what brings a deleted skill back — the
 * seeding does not, it installs only what a namespace never had.
 *
 * <p>What is bundled is read through {@link BundledSeeds}, like the start-up
 * and per-namespace seeding read it; the field diff and an agent's fields are
 * {@link FieldChange} and {@link AgentFieldMapper}, which the CLI shares.
 *
 * <p>A pending migration is identified by a stable {@link PendingMigration#id()}
 * derived from its entity type and name, so the UI can round-trip an "apply"
 * request without holding server-side state between calls.
 */
@Service
public class MigrationService {

    private static final Logger log = LoggerFactory.getLogger(MigrationService.class);

    /** Whether a stored record is absent (NEW) or present-but-different (CHANGED). */
    public enum Status { NEW, CHANGED }

    /** Supported entity types — also used as the id prefix and UI grouping label. */
    public enum EntityType {
        LLM_CONFIG("llm-config", "LLM Configs"),
        AGENT("agent", "Agents"),
        SKILL("skill", "Skills"),
        WORKFLOW("workflow", "Workflows");

        private final String slug;
        private final String label;

        EntityType(String slug, String label) { this.slug = slug; this.label = label; }

        public String slug()  { return slug; }
        public String label() { return label; }

        static EntityType fromSlug(String slug) {
            for (EntityType t : values()) if (t.slug.equals(slug)) return t;
            throw new IllegalArgumentException("Unknown migration entity type: " + slug);
        }
    }

    /**
     * One reviewable change. {@code diffs} is empty for NEW records, where
     * there is nothing to compare against.
     */
    public record PendingMigration(
            EntityType entityType,
            String name,
            Status status,
            List<FieldChange> diffs) {

        /** Stable, URL-safe id used to round-trip an apply request. */
        public String id() {
            return entityType.slug() + ":" + name;
        }
    }

    private final LlmConfigRepository llmConfigRepository;
    private final AgentManagement agentManagement;
    private final SkillRepository skillRepository;
    private final WorkflowDataRepository workflowDataRepository;
    private final ObjectMapper objectMapper;
    private final EncryptionHelper encryption;
    private final BundledSeeds seeds;
    private final AgentFieldMapper agentFieldMapper;
    /** Workflows carry {@code @class} type info — diffed and merged with the workflow stores' mapper. */
    private final ObjectMapper workflowMapper;

    /**
     * @param encryption decrypts stored {@code enc:} keys for the diff; without
     *                   it such keys cannot be compared and always count as different
     */
    public MigrationService(LlmConfigRepository llmConfigRepository,
                            AgentManagement agentManagement,
                            SkillRepository skillRepository,
                            WorkflowDataRepository workflowDataRepository,
                            ObjectMapper objectMapper,
                            Optional<EncryptionHelper> encryption,
                            JsonMapperFactory json) {
        this.llmConfigRepository = llmConfigRepository;
        this.agentManagement = agentManagement;
        this.skillRepository = skillRepository;
        this.workflowDataRepository = workflowDataRepository;
        this.objectMapper = objectMapper;
        this.encryption = encryption.orElseGet(EncryptionHelper::noEncryption);
        this.seeds = new BundledSeeds(objectMapper, json);
        this.agentFieldMapper = new AgentFieldMapper(objectMapper);
        this.workflowMapper = WorkflowObjectMapperFactory.create(json);
    }

    // ── Read: pending list ──────────────────────────────────────────────────────

    /** All pending migrations across every supported entity type. */
    public List<PendingMigration> pending() {
        List<PendingMigration> all = new ArrayList<>();
        all.addAll(pendingLlmConfigs());
        all.addAll(pendingAgents());
        all.addAll(pendingSkills());
        all.addAll(pendingWorkflows());
        return all;
    }

    private List<PendingMigration> pendingLlmConfigs() {
        List<PendingMigration> result = new ArrayList<>();
        for (BundledSeeds.Seed<LlmConfig> seed : seeds.llmConfigs()) {
            LlmConfig incoming = seed.record();
            Optional<LlmConfig> existing = llmConfigRepository.findByName(incoming.name());
            LlmConfig compared = existing.map(stored -> withStoredKeyIfSame(stored, incoming)).orElse(incoming);
            pendingFor(EntityType.LLM_CONFIG, incoming.name(), existing.orElse(null), compared, objectMapper)
                    .ifPresent(result::add);
        }
        return result;
    }

    private List<PendingMigration> pendingAgents() {
        List<PendingMigration> result = new ArrayList<>();
        for (BundledSeeds.Seed<ManagedAgent> seed : seeds.agents()) {
            Optional<ManagedAgent> existing = agentManagement.findByName(seed.name());
            pendingFor(EntityType.AGENT, seed.name(), existing.map(agentFieldMapper::toFields).orElse(null),
                    agentFieldMapper.toFields(seed.record()), objectMapper)
                    .ifPresent(result::add);
        }
        return result;
    }

    /** Bundled skills no stored skill carries the name of — NEW only, see the class comment. */
    private List<PendingMigration> pendingSkills() {
        List<PendingMigration> result = new ArrayList<>();
        for (BundledSeeds.Seed<Skill> seed : seeds.skills()) {
            if (skillRepository.findByName(seed.name()).isEmpty()) {
                result.add(new PendingMigration(EntityType.SKILL, seed.name(), Status.NEW, List.of()));
            }
        }
        return result;
    }

    /**
     * Workflows are stored under a file id, not an in-record name, so the seed's
     * file name (minus {@code .json}) is the identity — the same id
     * the seeding installs it under.
     */
    private List<PendingMigration> pendingWorkflows() {
        List<PendingMigration> result = new ArrayList<>();
        for (BundledSeeds.Seed<WorkflowData> seed : seeds.workflows()) {
            String id = seed.name();
            Optional<WorkflowData> existing = workflowDataRepository.findById(id);
            pendingFor(EntityType.WORKFLOW, id, existing.orElse(null), seed.record(), workflowMapper)
                    .ifPresent(result::add);
        }
        return result;
    }

    /** NEW if no stored record, CHANGED if it differs, empty if identical. */
    private Optional<PendingMigration> pendingFor(EntityType type, String name,
                                                  Object existing, Object incoming, ObjectMapper mapper) {
        if (existing == null) {
            return Optional.of(new PendingMigration(type, name, Status.NEW, List.of()));
        }
        List<FieldChange> diffs = FieldChange.between(existing, incoming, mapper);
        if (diffs.isEmpty()) return Optional.empty(); // up to date
        return Optional.of(new PendingMigration(type, name, Status.CHANGED, diffs));
    }

    // ── Write: apply one ────────────────────────────────────────────────────────

    /**
     * Applies the pending migration with the given {@link PendingMigration#id()}
     * by saving the bundled (classpath) version over the stored one.
     *
     * @return true if a matching pending migration was found and applied
     */
    public boolean apply(String migrationId) {
        int sep = migrationId.indexOf(':');
        if (sep < 0) throw new IllegalArgumentException("Malformed migration id: " + migrationId);
        EntityType type = EntityType.fromSlug(migrationId.substring(0, sep));
        String name = migrationId.substring(sep + 1);

        return switch (type) {
            case LLM_CONFIG -> applyLlmConfig(name);
            case AGENT -> applyAgent(name);
            case SKILL -> applySkill(name);
            case WORKFLOW -> applyWorkflow(name);
        };
    }

    /** Applies every currently-pending migration. Returns the number applied. */
    public int applyAll() {
        int applied = 0;
        for (PendingMigration p : pending()) {
            if (apply(p.id())) applied++;
        }
        return applied;
    }

    private boolean applyLlmConfig(String name) {
        Optional<LlmConfig> incoming = bundledLlmConfig(name);
        if (incoming.isEmpty()) return false;
        llmConfigRepository.save(incoming.get());
        log.info("Applied migration for LLM config '{}'", name);
        return true;
    }

    private boolean applyAgent(String name) {
        Optional<ManagedAgent> incoming = bundledAgent(name);
        if (incoming.isEmpty()) return false;
        Optional<ManagedAgent> stored = agentManagement.findByName(name);
        if (stored.isEmpty()) {
            agentManagement.create(incoming.get());
        } else {
            ObjectNode fields = agentFieldMapper.toFields(incoming.get());
            agentManagement.update(stored.get().id(), stored.get().version(), current -> agentFieldMapper.withFields(current, fields));
        }
        log.info("Applied migration for agent '{}'", name);
        return true;
    }

    /** Installs a bundled skill that is missing; a stored one of that name is never replaced. */
    private boolean applySkill(String name) {
        if (skillRepository.findByName(name).isPresent()) return false;
        Optional<Skill> incoming = seeds.skills().stream()
                .filter(seed -> seed.name().equals(name)).map(BundledSeeds.Seed::record).findFirst();
        if (incoming.isEmpty()) return false;
        skillRepository.save(incoming.get());
        log.info("Applied migration for skill '{}'", name);
        return true;
    }

    private boolean applyWorkflow(String id) {
        Optional<WorkflowData> incoming = bundledWorkflow(id);
        if (incoming.isEmpty()) return false;
        workflowDataRepository.save(id, incoming.get());
        log.info("Applied migration for workflow '{}'", id);
        return true;
    }

    // ── Write: apply one field ──────────────────────────────────────────────────

    /**
     * Applies a single top-level field of a pending migration: the bundled value
     * of {@code field} is copied into the stored record, everything else the
     * stored record has stays as it is. This is how an admin takes, say, a new
     * model name from the bundle without losing the API key that only the
     * stored copy carries.
     *
     * <p>A field the bundled version dropped is removed from the stored record.
     * NEW records have nothing stored to merge into and are not applicable.
     *
     * @return true if a stored record, a bundled record and the field were all
     *         found and the merged record was saved
     */
    public boolean applyField(String migrationId, String field) {
        int sep = migrationId.indexOf(':');
        if (sep < 0) throw new IllegalArgumentException("Malformed migration id: " + migrationId);
        EntityType type = EntityType.fromSlug(migrationId.substring(0, sep));
        String name = migrationId.substring(sep + 1);

        boolean applied = switch (type) {
            case LLM_CONFIG -> bundledLlmConfig(name)
                    .flatMap(incoming -> llmConfigRepository.findByName(name)
                            .flatMap(stored -> mergeField(stored, incoming, field, LlmConfig.class, objectMapper)))
                    .map(merged -> { llmConfigRepository.save(merged); return true; })
                    .orElse(false);
            case AGENT -> bundledAgent(name)
                    .flatMap(incoming -> agentManagement.findByName(name)
                            .flatMap(stored -> mergeField(agentFieldMapper.toFields(stored), agentFieldMapper.toFields(incoming),
                                    field, ObjectNode.class, objectMapper)
                                    .map(merged -> agentManagement.update(stored.id(), stored.version(),
                                            current -> agentFieldMapper.withFields(current, merged)))))
                    .isPresent();
            case SKILL -> false; // only ever NEW: nothing stored to merge into
            case WORKFLOW -> bundledWorkflow(name)
                    .flatMap(incoming -> workflowDataRepository.findById(name)
                            .flatMap(stored -> mergeField(stored, incoming, field, WorkflowData.class, workflowMapper)))
                    .map(merged -> { workflowDataRepository.save(name, merged); return true; })
                    .orElse(false);
        };
        if (applied) log.info("Applied field '{}' of migration '{}'", field, migrationId);
        return applied;
    }

    /**
     * {@code stored} with only {@code field} taken from {@code incoming}, going
     * through JSON so it works for every entity type alike. Empty when neither
     * side has the field (nothing to apply — e.g. the diff's pseudo rows).
     */
    static <T> Optional<T> mergeField(T stored, T incoming, String field, Class<T> type, ObjectMapper mapper) {
        try {
            ObjectNode storedNode   = mapper.valueToTree(stored);
            ObjectNode incomingNode = mapper.valueToTree(incoming);
            if (!storedNode.has(field) && !incomingNode.has(field)) return Optional.empty();
            JsonNode value = incomingNode.get(field);
            if (value == null) storedNode.remove(field); else storedNode.set(field, value);
            return Optional.of(mapper.treeToValue(storedNode, type));
        } catch (Exception e) {
            log.warn("Could not merge field '{}' into {}: {}", field, type.getSimpleName(), e.getMessage());
            return Optional.empty();
        }
    }

    // ── Read: bundled records ───────────────────────────────────────────────────

    private Optional<LlmConfig> bundledLlmConfig(String name) {
        return seeds.llmConfig(name);
    }

    private Optional<ManagedAgent> bundledAgent(String name) {
        return seeds.agent(name);
    }

    private Optional<WorkflowData> bundledWorkflow(String id) {
        return seeds.workflow(id);
    }

    // ── helpers ─────────────────────────────────────────────────────────────────

    /**
     * The bundled config carrying the stored key when both keys resolve to the
     * same secret, so the diff does not report a difference that is only the
     * store's encryption or a placeholder the environment fills in.
     */
    private LlmConfig withStoredKeyIfSame(LlmConfig stored, LlmConfig incoming) {
        return sameSecret(stored.apiKey(), incoming.apiKey()) ? incoming.withApiKey(stored.apiKey()) : incoming;
    }

    private boolean sameSecret(String a, String b) {
        return Objects.equals(plaintext(a), plaintext(b));
    }

    /** {@code ${VAR}} expanded and {@code enc:}/{@code plain:} stripped; the value itself when that fails. */
    private String plaintext(String key) {
        if (key == null) return null;
        try {
            // The process environment on purpose: the diff is the installation's, the same for whoever looks.
            return encryption.resolve(EnvVarResolver.system().resolve(key));
        } catch (RuntimeException e) {
            return key;
        }
    }
}
