package ai.mindconnect.agent.voice;

import java.util.Map;

/**
 * What the user message of a turn that came by voice carries in its metadata: {@link #INPUT_MODE} =
 * {@link #VOICE} and the spoken language under {@link #LANGUAGE}. It is kept with the message, so a
 * hook of the runtime knows a voice turn wherever the turn runs.
 */
public final class VoiceTurnMetadata {

    /** Metadata key on the user message of a turn: how the input came; {@link #VOICE} for a voice turn. */
    public static final String INPUT_MODE = "inputMode";

    /** The value of {@link #INPUT_MODE} on a turn that came by voice. */
    public static final String VOICE = "voice";

    /** Metadata key on the user message of a voice turn: the language the conversation is spoken in. */
    public static final String LANGUAGE = "spokenLanguage";

    private VoiceTurnMetadata() {
    }

    /** Whether a user message's metadata says its turn came by voice. */
    public static boolean isSpoken(Map<String, Object> metadata) {
        return VOICE.equals(metadata.get(INPUT_MODE));
    }
}
