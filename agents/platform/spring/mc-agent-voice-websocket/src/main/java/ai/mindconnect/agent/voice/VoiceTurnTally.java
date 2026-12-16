package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.voice.protocol.VoiceEvent;

import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The way out of one turn (or the greeting) to the client, with the turn's name in the log: its frames
 * are counted by type on their way out, and how long its speech took to synthesize, for what the log
 * tells about the turn when it ends. Never what was said.
 */
final class VoiceTurnTally implements VoiceOutput {

    private final String label;
    private final VoiceOutput output;
    private final Map<String, Integer> framesByType = new TreeMap<>();
    private long audioBytes;
    private int sentencesSynthesized;
    private long synthesisMillis;
    private long longestSynthesisMillis;

    /** @param label what the log calls the turn, short and unique in its conversation */
    VoiceTurnTally(String label, VoiceOutput output) {
        this.label = label;
        this.output = output;
    }

    String label() {
        return label;
    }

    @Override
    public void send(VoiceEvent event) {
        String type = event instanceof VoiceEvent.Error error ? "error " + error.code() : event.type();
        synchronized (this) {
            framesByType.merge(type, 1, Integer::sum);
        }
        output.send(event);
    }

    @Override
    public void sendAudio(byte[] audio) {
        synchronized (this) {
            framesByType.merge("audio", 1, Integer::sum);
            audioBytes += audio == null ? 0 : audio.length;
        }
        output.sendAudio(audio);
    }

    synchronized void synthesized(long millis) {
        sentencesSynthesized++;
        synthesisMillis += millis;
        longestSynthesisMillis = Math.max(longestSynthesisMillis, millis);
    }

    synchronized int sentencesSpoken() {
        return framesByType.getOrDefault("speech", 0);
    }

    /** E.g. {@code 3 sentences spoken, 41230 audio bytes; synthesis 3 calls 2210 ms (longest 950 ms); frames ...}. */
    synchronized String summary() {
        return sentencesSpoken() + " sentences spoken, " + audioBytes + " audio bytes; synthesis "
                + sentencesSynthesized + " calls " + synthesisMillis + " ms (longest " + longestSynthesisMillis
                + " ms); frames " + (framesByType.isEmpty() ? "none" : framesByType.entrySet().stream()
                .map(entry -> entry.getKey() + " " + entry.getValue()).collect(Collectors.joining(", ")));
    }
}
