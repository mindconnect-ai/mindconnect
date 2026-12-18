package ai.mindconnect.agent.plugin.llm.transcription;

import java.time.Duration;
import java.util.function.ObjLongConsumer;

import ai.mindconnect.channel.ChannelRegistry;
import ai.mindconnect.channel.Subscription;

/**
 * One channel per transcription job, where its events are published and a client attaches to watch them: it replays
 * from a buffer for a late joiner and gives each subscriber a bounded queue, so a slow reader never holds the producer
 * up. The channel id is a name, not a permission: whoever subscribes has checked who may read the job.
 */
final class TranscriptionChannel {

    /** An idle job's channel is worth nothing after this; the result is in the task. */
    private static final Duration IDLE_EVICTION = Duration.ofMinutes(30);

    private final ChannelRegistry channelRegistry = new ChannelRegistry().withIdleEviction(IDLE_EVICTION);

    /** Never blocks, never throws at the caller. */
    void publish(String taskId, TranscriptionEvent event) {
        channelRegistry.<TranscriptionEvent>channel(Transcription.channelId(taskId)).publish(event);
    }

    /**
     * The job's events after {@code afterSeq}, each with its sequence number, from the buffer first, then live, until
     * the subscription is closed.
     */
    Subscription subscribe(String taskId, long afterSeq, ObjLongConsumer<TranscriptionEvent> consumer) {
        return channelRegistry.<TranscriptionEvent>channel(Transcription.channelId(taskId))
                .subscribe(afterSeq, event -> consumer.accept(event.value(), event.seq()));
    }
}
