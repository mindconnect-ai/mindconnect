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
 * How an agent talks in a voice conversation: the LLM configs it transcribes and speaks with, by name (an
 * alias counts as a name), and the greeting it says when a conversation opens. Kept in the agent's
 * metadata under {@link #METADATA_KEY}, as the fields {@link #SPEECH_TO_TEXT}, {@link #TEXT_TO_SPEECH}
 * and {@link #GREETING} of a map that holds other voice settings beside them. A config the agent leaves
 * out, or names but cannot be found, is the installation's default. Read and written here alone, so
 * whoever writes the map keeps its other entries.
 *
 * @param speechToText the config that transcribes what is said to the agent; {@code null} for the default
 * @param textToSpeech the config that speaks the agent's answers; {@code null} for the default
 * @param greeting     said as it is when a voice conversation opens; {@code null} for none
 */
public record AgentVoiceSetting(String speechToText, String textToSpeech, String greeting) {

    /** The key in the agent's metadata of the map the fields are kept in. */
    public static final String METADATA_KEY = "voice";
    public static final String SPEECH_TO_TEXT = "speechToText";
    public static final String TEXT_TO_SPEECH = "textToSpeech";
    public static final String GREETING = "greeting";

    private static final Logger log = LoggerFactory.getLogger(AgentVoiceSetting.class);

    /** A blank name or greeting is none. */
    public AgentVoiceSetting {
        speechToText = textOrNull(speechToText);
        textToSpeech = textOrNull(textToSpeech);
        greeting = textOrNull(greeting);
    }

    /** Neither name nor greeting: the installation's defaults for both configs, and no greeting. */
    public static AgentVoiceSetting of() {
        return new AgentVoiceSetting(null, null, null);
    }

    /** The fields an agent's metadata holds; none where it holds none, or no text. */
    public static AgentVoiceSetting ofAgent(Map<String, ?> metadata) {
        if (metadata == null || !(metadata.get(METADATA_KEY) instanceof Map<?, ?> voice)) return of();
        return new AgentVoiceSetting(text(voice.get(SPEECH_TO_TEXT)), text(voice.get(TEXT_TO_SPEECH)),
                text(voice.get(GREETING)));
    }

    public AgentVoiceSetting withSpeechToText(String changed) {
        return new AgentVoiceSetting(changed, textToSpeech, greeting);
    }

    public AgentVoiceSetting withTextToSpeech(String changed) {
        return new AgentVoiceSetting(speechToText, changed, greeting);
    }

    public AgentVoiceSetting withGreeting(String changed) {
        return new AgentVoiceSetting(speechToText, textToSpeech, changed);
    }

    /**
     * {@code metadata} with these fields in its voice map, every other entry of it and of the map kept; a
     * field that is none is taken out, and a voice map left empty with it.
     */
    public Map<String, Object> writeTo(Map<String, ?> metadata) {
        Map<String, Object> written = metadata == null ? new HashMap<>() : new HashMap<>(metadata);
        Map<Object, Object> voice = new LinkedHashMap<>();
        if (written.get(METADATA_KEY) instanceof Map<?, ?> stored) voice.putAll(stored);
        put(voice, SPEECH_TO_TEXT, speechToText);
        put(voice, TEXT_TO_SPEECH, textToSpeech);
        put(voice, GREETING, greeting);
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

    private static void put(Map<Object, Object> voice, String key, String value) {
        if (value == null) {
            voice.remove(key);
        } else {
            voice.put(key, value);
        }
    }

    private static String text(Object value) {
        return value instanceof String text ? text : null;
    }

    private static String textOrNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
