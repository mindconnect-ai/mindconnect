package ai.mindconnect.llm.model.assemblyai;

import java.time.Duration;

/**
 * How {@link AssemblyAiPreRecordedTranscriptionModel} waits for a transcript AssemblyAI works on: a short first
 * wait, since a spoken utterance of a few seconds is often done by then, doubling up to the longest
 * wait, which keeps a long recording well below the API's limit of 60 reads a minute, and the time
 * after which it gives up.
 *
 * @param firstWait   before the first look at the transcript
 * @param longestWait the most between two looks
 * @param timeout     from the submission on, after which the wait fails
 */
public record TranscriptPolling(Duration firstWait, Duration longestWait, Duration timeout) {

    /**
     * Generous in the timeout, as the OpenAI-compatible transcription is, because the same gateway
     * transcribes long recordings too.
     */
    public static final TranscriptPolling DEFAULT =
            new TranscriptPolling(Duration.ofMillis(250), Duration.ofSeconds(3), Duration.ofMinutes(15));

    public TranscriptPolling {
        if (firstWait.isNegative() || firstWait.isZero() || longestWait.compareTo(firstWait) < 0
                || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("polling needs 0 < firstWait <= longestWait and a positive timeout");
        }
    }

    /** The wait after {@code previous}: twice as long, at most {@link #longestWait}. */
    Duration after(Duration previous) {
        Duration doubled = previous.multipliedBy(2);
        return doubled.compareTo(longestWait) > 0 ? longestWait : doubled;
    }
}
