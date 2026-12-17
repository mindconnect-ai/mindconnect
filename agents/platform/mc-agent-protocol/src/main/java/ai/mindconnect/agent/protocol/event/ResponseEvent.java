package ai.mindconnect.agent.protocol.event;

import ai.mindconnect.agent.protocol.IncompleteReason;
import ai.mindconnect.agent.protocol.ResponseError;
import ai.mindconnect.agent.protocol.Usage;
import ai.mindconnect.agent.protocol.item.ConversationItemRecord;

import java.util.Map;


/**
 * Semantic stream events of one response. Every event carries the response id
 * and a per-response, strictly increasing {@code seq} — reconnecting clients
 * resume with {@code afterSeq} and can never miss an item, only delta events
 * (whose content is contained in the finished item anyway).
 *
 * <p>Almost all events are <b>projections</b> of transcript operations:
 * appending an item yields {@code OutputItemAdded}/{@code Done},
 * status changes yield the lifecycle events. Only the delta events originate
 * elsewhere (the LLM adapter). Replaying a stream from {@code afterSeq=0}
 * re-renders the stored items — the stream is derived state, never the truth.
 *
 * <p>Streams are flat: a sub-agent's events live on the child response's own
 * stream (subscribe by the {@code AgentCall} item's {@code childResponseId}).
 * Aggregation over a tree is a subscription option, not an event structure.
 *
 * <p>May grow in a minor release: a new kind may join this family. A {@code switch} over it outside this
 * SDK should have a {@code default} branch, so code compiled against this version keeps working.
 */
public sealed interface ResponseEvent {

    String responseId();

    long seq();

    record Created(String responseId, long seq) implements ResponseEvent {}

    record InProgress(String responseId, long seq) implements ResponseEvent {}

    record Completed(String responseId, long seq, Usage usage) implements ResponseEvent {}

    record Incomplete(String responseId, long seq, IncompleteReason reason) implements ResponseEvent {}

    record Failed(String responseId, long seq, ResponseError error) implements ResponseEvent {}

    record Cancelled(String responseId, long seq) implements ResponseEvent {}

    /**
     * A new output item exists. For streamed items (assistant text, function
     * call arguments) the envelope may still be partial — deltas follow, then
     * {@link OutputItemDone} with the final envelope.
     */
    record OutputItemAdded(String responseId, long seq, ConversationItemRecord entry) implements ResponseEvent {}

    /** The item is final. Always fired, also for items that never streamed. */
    record OutputItemDone(String responseId, long seq, ConversationItemRecord entry) implements ResponseEvent {}

    /** A chunk of assistant message text for the item {@code itemId}; deltas are live only, absent from replays. */
    record OutputTextDelta(String responseId, long seq, String itemId, String delta) implements ResponseEvent {}

    /** A chunk of streamed function-call arguments for the item {@code itemId}. */
    record ArgumentsDelta(String responseId, long seq, String itemId, String delta) implements ResponseEvent {}

    /** A chunk of reasoning text for the item {@code itemId}. */
    record ReasoningDelta(String responseId, long seq, String itemId, String delta) implements ResponseEvent {}

    /**
     * Something a RUNTIME did that this protocol has no word for, such as a
     * compaction starting. Extension arrives as DATA under a namespaced kind,
     * never as a new subtype, which would break sealed exhaustiveness,
     * serialization totality and backend neutrality.
     *
     * <p>Ephemeral, like the deltas: a replay cannot show it again, so anything
     * that must survive a reconnect has to be an item.
     *
     * @param kind namespaced identifier, e.g. {@code mc.review.started}
     * @param data payload for that kind; keep it to simple JSON-able values
     */
    record Activity(String responseId, long seq, String kind, Map<String, Object> data)
            implements ResponseEvent {

        public Activity {
            data = data == null ? Map.of() : Map.copyOf(data);
        }
    }
}
