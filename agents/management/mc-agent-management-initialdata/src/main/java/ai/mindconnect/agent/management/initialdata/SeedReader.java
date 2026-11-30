package ai.mindconnect.agent.management.initialdata;

import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.format.AgentJson;
import ai.mindconnect.agent.skill.domain.Skill;
import ai.mindconnect.agent.skill.domain.SkillSource;
import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The bundled agents, skills and LLM configs, read into the types the stores
 * save. The one place that knows their folders under {@code initial-data/}
 * and how each is parsed; where the entries come from is the host's business:
 * it turns a pattern relative to the seed root, e.g. {@code llm-configs/*.json},
 * into entries (a Spring host with {@code InitialDataPatternResolver}, from
 * every jar of the classpath).
 *
 * <ul>
 *   <li>{@code llm-configs/*.json} — an {@link LlmConfig}, identified by its {@code name};</li>
 *   <li>{@code agent-definitions/*.json} — a {@link ManagedAgent}, by its name, in the
 *       stored form or the one the earlier runtime wrote, see {@link AgentJson};</li>
 *   <li>{@code skills/*.md} — a {@code SKILL.md}, by the name in its front matter
 *       (the file name when it has none).</li>
 * </ul>
 * A file that cannot be read is logged and left out. Nothing is cached: the
 * callers read seldom, and each gets fresh instances to save.
 */
public final class SeedReader {

    private static final Logger log = LoggerFactory.getLogger(SeedReader.class);

    private static final String LLM_CONFIGS = "llm-configs/*.json";
    private static final String AGENTS = "agent-definitions/*.json";
    private static final String SKILLS = "skills/*.md";

    private final ObjectMapper objectMapper;
    private final Function<String, List<InitialData>> entriesAt;

    /**
     * @param entriesAt the entries matching a pattern relative to the seed root,
     *                  e.g. {@code skills/*.md}
     */
    public SeedReader(ObjectMapper objectMapper, Function<String, List<InitialData>> entriesAt) {
        this.objectMapper = objectMapper;
        this.entriesAt = entriesAt;
    }

    public List<LlmConfig> llmConfigs() {
        List<LlmConfig> seeds = new ArrayList<>();
        for (InitialData entry : entriesAt.apply(LLM_CONFIGS)) {
            try (InputStream in = entry.open()) {
                seeds.add(objectMapper.readerFor(LlmConfig.class).readValue(in));
            } catch (Exception e) {
                log.warn("Failed to read an LLM config from {}: {}", entry.name(), e.getMessage());
            }
        }
        return seeds;
    }

    public List<ManagedAgent> agents() {
        AgentJson files = new AgentJson(objectMapper);
        List<ManagedAgent> seeds = new ArrayList<>();
        for (InitialData entry : entriesAt.apply(AGENTS)) {
            try {
                seeds.add(files.read(text(entry)));
            } catch (Exception e) {
                log.warn("Failed to read an agent from {}: {}", entry.name(), e.getMessage());
            }
        }
        return seeds;
    }

    /**
     * Shipped skills, as {@link SkillSource#MANAGED}. A file without
     * instructions, or with a name that is not lower-case letters, digits and
     * dashes, is logged and left out.
     */
    public List<Skill> skills() {
        List<Skill> seeds = new ArrayList<>();
        for (InitialData entry : entriesAt.apply(SKILLS)) {
            try {
                Skill skill = Skill.fromMarkdown(entry.id(), text(entry), SkillSource.MANAGED, null);
                if (skill == null) {
                    log.warn("Initial skill {} has no instructions, or a name that is not lower-case "
                            + "letters, digits and dashes — skipping", entry.name());
                    continue;
                }
                seeds.add(skill);
            } catch (Exception e) {
                log.warn("Failed to read skill from {}: {}", entry.name(), e.getMessage());
            }
        }
        return seeds;
    }

    private static String text(InitialData entry) throws IOException {
        try (InputStream in = entry.open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
