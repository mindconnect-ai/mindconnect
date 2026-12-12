package ai.mindconnect.agent.voice;

/**
 * The server's voice defaults ({@code mindconnect.voice.*}).
 *
 * @param speechToTextConfig the LLM config (or alias) that transcribes
 * @param textToSpeechConfig the LLM config (or alias) that speaks; answers stay
 *                           text-only while no config of that name exists
 * @param language           the spoken language when a client names none
 * @param maxUtteranceBytes  how much audio one utterance may carry
 * @param minConfidence      how sure the transcription must be, from 0 to 1, for a recording to count as
 *                           said: below it the recording is taken as nothing heard. A transcription that
 *                           tells no confidence is taken as it is
 */
public record VoiceConfig(String speechToTextConfig, String textToSpeechConfig, String language,
                          int maxUtteranceBytes, double minConfidence) {

    /** The confidence below which a transcript counts as nothing heard, unless the server sets its own. */
    public static final double MIN_CONFIDENCE = 0.3;
}
