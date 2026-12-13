package ai.mindconnect.agent.api.service;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The LLM configs an agent transcribes and speaks with, by name (an alias counts as a name): kept in the
 * agent's metadata under {@link #METADATA_KEY}, as the fields {@link #SPEECH_TO_TEXT} and
 * {@link #TEXT_TO_SPEECH} of a map that holds other voice settings beside them. What the agent leaves
 * out, or names but cannot be found, is the installation's default. Read and written here alone, so
 * whoever writes the map keeps its other entries.
 *
 * @param speechToText the config that transcribes what is said to the agent; {@code null} for the default
 * @param textToSpeech the config that speaks the agent's answers; {@code null} for the default
 */
public record AgentSpeechConfig(String speechToText, String textToSpeech) {

    /** The key in the agent's metadata of the map the two names are kept in. */
    public static final String METADATA_KEY = "voice";
    public static final String SPEECH_TO_TEXT = "speechToText";
    public static final String TEXT_TO_SPEECH = "textToSpeech";

    private static final Logger log = LoggerFactory.getLogger(AgentSpeechConfig.class);

    /** A blank name is none. */
    public AgentSpeechConfig {
        speechToText = nameOrNull(speechToText);
        textToSpeech = nameOrNull(textToSpeech);
    }

    /** Neither name: the installation's defaults for both. */
    public static AgentSpeechConfig of() {
        return new AgentSpeechConfig(null, null);
    }

    /** The names an agent's metadata holds; none where it holds none, or no text. */
    public static AgentSpeechConfig ofAgent(Map<String, ?> metadata) {
        if (metadata == null || !(metadata.get(METADATA_KEY) instanceof Map<?, ?> voice)) return of();
        return new AgentSpeechConfig(text(voice.get(SPEECH_TO_TEXT)), text(voice.get(TEXT_TO_SPEECH)));
    }

    /**
     * {@code metadata} with these names in its voice map, every other entry of it and of the map kept; a
     * name that is none is taken out, and a voice map left empty with it.
     */
    public Map<String, Object> writeTo(Map<String, ?> metadata) {
        Map<String, Object> written = metadata == null ? new HashMap<>() : new HashMap<>(metadata);
        Map<Object, Object> voice = new LinkedHashMap<>();
        if (written.get(METADATA_KEY) instanceof Map<?, ?> stored) voice.putAll(stored);
        put(voice, SPEECH_TO_TEXT, speechToText);
        put(voice, TEXT_TO_SPEECH, textToSpeech);
        if (voice.isEmpty()) {
            written.remove(METADATA_KEY);
        } else {
            written.put(METADATA_KEY, voice);
        }
        return written;
    }

    /**
     * The config to transcribe with: the agent's where it names one that {@code findResolvedConfig} finds,
     * else {@code installationDefault}. One it names but is not found is logged as a warning.
     *
     * @param agentName          the agent's name, for the warning
     * @param findResolvedConfig finds a config by name, an alias followed to the config behind it
     */
    public String speechToTextOr(String installationDefault, String agentName,
                                 Function<String, Optional<LlmConfig>> findResolvedConfig) {
        return found(speechToText, installationDefault, agentName, "speech-to-text", findResolvedConfig);
    }

    /** As {@link #speechToTextOr}, for the config to speak with. */
    public String textToSpeechOr(String installationDefault, String agentName,
                                 Function<String, Optional<LlmConfig>> findResolvedConfig) {
        return found(textToSpeech, installationDefault, agentName, "text-to-speech", findResolvedConfig);
    }

    /**
     * Of {@code configs}, those an agent may name for {@code type}: a config of that type, or an alias that
     * leads to one among {@code configs}. In their order.
     */
    public static List<LlmConfig> configsOfType(List<LlmConfig> configs, LlmConfigType type) {
        Map<String, LlmConfig> byName = new HashMap<>();
        configs.forEach(config -> byName.putIfAbsent(config.name(), config));
        return configs.stream().filter(config -> {
            try {
                return config.resolveAlias(byName::get).type() == type;
            } catch (IllegalStateException brokenAlias) {
                return false;
            }
        }).toList();
    }

    private static String found(String named, String installationDefault, String agentName, String what,
                                Function<String, Optional<LlmConfig>> findResolvedConfig) {
        if (named == null) return installationDefault;
        if (exists(named, findResolvedConfig)) return named;
        log.warn("Agent '{}' names the {} config '{}', which does not exist; the default '{}' is used",
                agentName, what, named, installationDefault);
        return installationDefault;
    }

    private static boolean exists(String name, Function<String, Optional<LlmConfig>> findResolvedConfig) {
        try {
            return findResolvedConfig.apply(name).isPresent();
        } catch (IllegalStateException brokenAlias) {
            return false;
        }
    }

    private static void put(Map<Object, Object> voice, String key, String name) {
        if (name == null) {
            voice.remove(key);
        } else {
            voice.put(key, name);
        }
    }

    private static String text(Object value) {
        return value instanceof String text ? text : null;
    }

    private static String nameOrNull(String name) {
        return name == null || name.isBlank() ? null : name.strip();
    }
}
