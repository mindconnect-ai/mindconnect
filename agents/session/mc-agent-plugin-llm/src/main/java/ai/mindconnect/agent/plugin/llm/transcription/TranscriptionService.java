package ai.mindconnect.agent.plugin.llm.transcription;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.function.ObjLongConsumer;

import ai.mindconnect.channel.Subscription;

/**
 * Transcription as a job on the task queue: the recording is stored for the scope's user, a task is queued, and
 * the job is found again by its id. A long recording outlasts a connection, and the queue retries and survives a
 * restart. The recording stays in the file store afterwards; nothing here deletes it.
 *
 * <p>Who may use which speech-to-text config and read which job is decided by the access plugin, where one is
 * installed: only the requester and the system read a job.
 */
public interface TranscriptionService {

    /** The LLM config a job uses when the submission names none; an alias of this name decides what serves. */
    String DEFAULT_CONFIG_NAME = "speech-to-text";

    /**
     * Stores the recording as the scope's user's file and queues its transcription.
     *
     * @return the job, queued
     * @throws IllegalStateException if the scope has no user
     */
    Transcription submit(TranscriptionSubmission submission) throws IOException;

    /**
     * The job after it has ended or {@code wait} — at most 60 seconds — has passed; still running is an answer
     * too. Zero answers at once.
     *
     * @return empty for an id no job has
     */
    Optional<Transcription> findTranscription(String id, Duration wait);

    /**
     * Hands {@code listener} the job's events after {@code afterSeq}, from the buffer first, then live, until the
     * subscription is closed: a job that has ended as one event from its record. Each event comes with its sequence
     * number, the cursor for the next call, so a dropped connection resumes without a gap; the one event of a job
     * that had ended carries {@code 0}, as nothing follows it.
     *
     * @return empty for an id no job has
     */
    Optional<Subscription> listen(String id, long afterSeq, ObjLongConsumer<TranscriptionEvent> listener);
}
