package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.initialdata.AgentFieldMapper;
import ai.mindconnect.agent.management.initialdata.FieldChange;
import ai.mindconnect.agent.management.initialdata.SeedReader;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Seeds the bundled agents, skills and LLM configs on startup — from every jar
 * on the classpath, so a module that ships agents or skills of its own is
 * seeded like the bundled ones. Read and compared by the code the admin app
 * uses ({@link SeedReader}, {@link FieldChange}); the policy is the CLI's:
 * <ul>
 *   <li>an LLM config or agent no record carries the name of is imported; one
 *       whose stored record differs is shown as a diff, secrets masked, and
 *       overwritten only when {@link ConfirmOverwrite} says so;</li>
 *   <li>a skill is imported when no stored skill carries its name and never
 *       overwritten: it is prose somebody has since made their own.</li>
 * </ul>
 * No workflows and no registries: the CLI stores neither.
 */
@Component
public class InitialDataLoader {

    private static final Logger log = LoggerFactory.getLogger(InitialDataLoader.class);

    /** Where the seeds are: every jar's {@code initial-data/}. */
    private static final String CLASSPATH = "classpath*:initial-data/";

    /** Called when a stored entity differs from the classpath version. Return true to overwrite. */
    @FunctionalInterface
    public interface ConfirmOverwrite {
        boolean confirm(String entityType, String name, String diff);
    }

    private final LlmConfigRepository llmConfigRepository;
    private final AgentManagement agentManagement;
    private final SkillRepository skillRepository;
    private final ObjectMapper objectMapper;
    private final SeedReader seedReader;
    private final AgentFieldMapper agentFieldMapper;

    public InitialDataLoader(LlmConfigRepository llmConfigRepository,
                             AgentManagement agentManagement,
                             SkillRepository skillRepository,
                             ObjectMapper objectMapper) {
        this.llmConfigRepository = llmConfigRepository;
        this.agentManagement = agentManagement;
        this.skillRepository = skillRepository;
        this.objectMapper = objectMapper;
        this.seedReader = new SeedReader(objectMapper, pattern -> InitialDataPatternResolver.resolve(CLASSPATH + pattern));
        this.agentFieldMapper = new AgentFieldMapper(objectMapper);
    }

    public void load(ConfirmOverwrite confirm) {
        loadLlmConfigs(confirm);
        loadAgents(confirm);
        loadSkills();
    }

    private void loadLlmConfigs(ConfirmOverwrite confirm) {
        for (LlmConfig incoming : seedReader.llmConfigs()) {
            try {
                llmConfigRepository.findByName(incoming.name()).ifPresentOrElse(existing -> {
                    String diff = render(FieldChange.between(existing, incoming, objectMapper));
                    if (diff.isEmpty()) {
                        log.debug("LLM config '{}' is up to date — skipping", incoming.name());
                    } else if (confirm.confirm("LLM config", incoming.name(), diff)) {
                        llmConfigRepository.save(incoming);
                        log.info("Updated LLM config '{}'", incoming.name());
                    } else {
                        log.debug("LLM config '{}' update skipped by user", incoming.name());
                    }
                }, () -> {
                    llmConfigRepository.save(incoming);
                    log.info("Imported LLM config '{}'", incoming.name());
                });
            } catch (RuntimeException e) {
                log.warn("Failed to load LLM config '{}': {}", incoming.name(), e.getMessage());
            }
        }
    }

    private void loadAgents(ConfirmOverwrite confirm) {
        for (ManagedAgent incoming : seedReader.agents()) {
            String name = incoming.definition().name();
            try {
                agentManagement.findAgentByName(name).ifPresentOrElse(existing -> {
                    String diff = render(FieldChange.between(
                            agentFieldMapper.toFields(existing), agentFieldMapper.toFields(incoming), objectMapper));
                    if (diff.isEmpty()) {
                        log.debug("Agent '{}' is up to date — skipping", name);
                    } else if (confirm.confirm("agent", name, diff)) {
                        // It stays the agent it is: its id, and so what refers to it, is kept.
                        agentManagement.update(existing.id(), existing.version(), stored -> incoming);
                        log.info("Updated agent '{}'", name);
                    } else {
                        log.debug("Agent '{}' update skipped by user", name);
                    }
                }, () -> {
                    agentManagement.create(incoming);
                    log.info("Imported agent '{}'", name);
                });
            } catch (RuntimeException e) {
                log.warn("Failed to load agent '{}': {}", name, e.getMessage());
            }
        }
    }

    private void loadSkills() {
        for (Skill incoming : seedReader.skills()) {
            try {
                if (skillRepository.findByName(incoming.name()).isEmpty()) {
                    skillRepository.save(incoming);
                    log.info("Imported skill '{}'", incoming.name());
                }
            } catch (RuntimeException e) {
                log.warn("Failed to load skill '{}': {}", incoming.name(), e.getMessage());
            }
        }
    }

    /** One line per changed field, {@code before → after}; empty when nothing changed. */
    private static String render(List<FieldChange> changes) {
        StringBuilder text = new StringBuilder();
        for (FieldChange change : changes) {
            text.append("  ").append(change.field()).append(": ")
                    .append(change.before()).append(" → ").append(change.after()).append("\n");
        }
        return text.toString();
    }
}
