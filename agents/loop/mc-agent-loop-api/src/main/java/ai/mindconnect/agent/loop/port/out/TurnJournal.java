package ai.mindconnect.agent.loop.port.out;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnProgress;

/**
 * Everything a turn needs to go on, in one place: the conversation it writes
 * into, how far it has come, and whether it was told to stop. An instance is
 * bound to one session and one turn.
 *
 * <p>The loop keeps nothing between two calls. A turn that waited — for a
 * tool, or for an answer to what a call asked — is resumed from what this
 * journal says, possibly by another process: the questions of its calls and
 * their answers are messages here like everything else.
 *
 * <p>This is also where storage meets {@link TurnMessage}: the adapter maps
 * its stored messages into it on {@link #load} and out of it on
 * {@link #append}, serialising tool calls and results into whatever shape
 * its store keeps. {@code turnId} and metadata go in and come back
 * unchanged — the loop reads its own state from them.
 */
public interface TurnJournal {

    /**
     * The session's conversation, oldest first. Loading less than all of it
     * is a cost optimisation: what the model is sent is paired again whatever
     * a cut tore apart ({@link TurnHistory#asModelReadsIt}). Within the
     * running turn, shorten messages but never remove one: openness and
     * progress are counted from them.
     */
    List<TurnMessage> load();

    /**
     * Persists what one step of the turn produced and returns the messages
     * as stored, each with its id. One call per step, so an implementation
     * can write the step atomically. The messages already carry their turn
     * and, where a model call produced them, its usage.
     */
    List<TurnMessage> append(List<TurnMessage> messages);

    /**
     * Changes the metadata of one stored message and returns the message as it then stands: read,
     * changed and written as one step. What a message says is never changed.
     *
     * <p>{@code change} is handed the metadata as stored at that moment and runs inside the step,
     * so of two changes made at once the second sees what the first wrote. It has no effect beyond
     * what it returns: a journal that tries the step again runs it again. That the first answer to
     * what a call asks is the one that counts rests on this
     * ({@link TurnMessage#withInterruptionAnswer}).
     *
     * @throws IllegalArgumentException if the journal has no such message
     */
    TurnMessage updateMessageMetadata(String messageId, UnaryOperator<Map<String, Object>> change);

    /**
     * The model rounds this turn has turned and what they cost, counted from
     * the messages. An implementation that keeps its own counters — updated
     * in {@link #append} from {@link TurnMessage#usage()} — answers from
     * those instead.
     */
    default TurnProgress progress() {
        return TurnProgress.of(TurnHistory.currentTurn(load()));
    }

    /**
     * Whether this turn was told to stop. Asked between rounds, and what
     * reaches a turn that is waiting and holds no thread: the next resume
     * ends at once. Whoever cancels a turn marks it here first.
     */
    boolean cancelRequested();
}
