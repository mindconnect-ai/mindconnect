package ai.mindconnect.agent.loop.port.in;

import java.util.List;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.out.TurnJournal;
import ai.mindconnect.schema.TypeSchema;
import ai.mindconnect.common.Facade;

/**
 * The agent loop: runs one turn — one unit of conversation, from the user's
 * request to the model's answer or to the next thing the turn has to wait
 * for. What comes out is one {@link TurnOutcome}.
 *
 * <p>A loop holds nothing of a turn: what belongs to one comes in as its
 * {@link TurnContext}, and what the turn has done so far is in the context's
 * journal. A loop knows no task queue either. Running it in the background,
 * resuming it after a wait and starting the next turn are the caller's
 * business.
 *
 * <p>A loop is {@link AutoCloseable} because one put together for a program may
 * hold what it was made with — the model's HTTP clients, the connections to MCP
 * servers, the tool plugins — and closing it is how the program lets go of them.
 * A loop that holds nothing has nothing to close.
 */
@Facade
public interface AgentLoop extends AutoCloseable {

    /**
     * Starts the turn: appends the user's message to the conversation and
     * turns the turn to its end — or to its next wait.
     *
     * <p>Returns even when the turn is NOT finished: waiting only for a tool
     * is a {@link TurnOutcome#waiting} and the caller calls
     * {@link #resume} once those calls are done. Waiting here would hold a
     * thread and all state for an unknown time — and not survive a restart.
     *
     * <p>Running the same request again — a worker repeating its task after
     * a crash — does not append the message a second time; the turn goes on
     * from where the conversation says it is.
     *
     * @param userMessage what the user said, a {@link TurnMessage.Type#USER}
     *                    message not stored yet
     */
    TurnOutcome run(TurnContext turn, TurnMessage userMessage);

    /**
     * Continues a turn that returned waiting, with the answers to what it
     * listed in {@link TurnOutcome#interruptions()} — an approval, a reply to a
     * question; none when it waited only for tools to finish. Each answer is
     * written onto its question in the journal ({@link InterruptionAnswer#writeOnto}),
     * and the turn goes on from what the journal says: the user's message,
     * everything the turn did, what its calls asked, its rounds and their cost
     * are there. So any loop over the same journal can resume the turn — after
     * a restart too — and resuming twice is harmless.
     *
     * @throws IllegalArgumentException for an answer to a call that does not wait — one that asked
     *                                  nothing, or was answered before — and for one of another
     *                                  kind than its question — a reply in words to an approval,
     *                                  an approval to a question; none of the answers is written then
     */
    TurnOutcome resume(TurnContext turn, List<InterruptionAnswer> answers);

    /** As {@link #resume(TurnContext, List)}; with no answer for a turn that waited only for tools. */
    default TurnOutcome resume(TurnContext turn, InterruptionAnswer... answers) {
        return resume(turn, List.of(answers));
    }

    /**
     * Asks {@code question} in {@code conversation} and returns the answer: a turn run
     * to its end, nobody watching. A further question in the same conversation
     * continues it. A turn that ends without an answer — it waits for a person, ran out of
     * output tokens, was cancelled — is not passed off as an empty answer: it is thrown as a
     * {@link TurnNotCompletedException}, whose outcome says why and what to answer to
     * {@link #resume} it.
     */
    default String ask(TurnJournal conversation, String question) {
        TurnOutcome outcome = run(TurnContext.of(conversation), TurnMessage.user(question));
        if (outcome.status() != TurnOutcome.Status.COMPLETED) {
            throw new TurnNotCompletedException(outcome);
        }
        return outcome.text();
    }

    /**
     * As {@link #ask(TurnJournal, String)}, with the answer as a value of {@code answerType} — a record or a
     * simple class of strings, numbers, booleans, enums and lists ({@link TypeSchema}). The turn is offered
     * the {@link TurnHistory#ANSWER_TOOL}, whose parameters are the type's schema, and gives its answer by
     * calling it; tools and sub-agents work before that as in any turn. Arguments that do not fit the schema
     * are handed back to the model as the call's error, and a turn that answers in plain text is reminded
     * once. The answer is stored as the turn's final message, as JSON text.
     *
     * @throws TurnNotCompletedException as {@link #ask(TurnJournal, String)} does
     * @throws TurnFailedException       of kind {@link TurnFailure.Kind#ANSWER_NOT_GIVEN} when the turn ended
     *                                   without an answer that fits, the reminder notwithstanding
     * @throws IllegalArgumentException  for a type no schema describes
     */
    default <T> T ask(TurnJournal conversation, String question, Class<T> answerType) {
        TurnContext turn = TurnContext.of(conversation);
        TurnMessage asked = TurnMessage.user(question)
                .with(TurnHistory.ANSWER_SCHEMA, TypeSchema.of(answerType).schema().toMap());
        TurnOutcome outcome = run(turn, asked);
        if (outcome.status() != TurnOutcome.Status.COMPLETED) {
            throw new TurnNotCompletedException(outcome);
        }
        return TurnHistory.answer(outcome.answer().orElseThrow(), turn.turnId(), answerType);
    }

    /**
     * Cancels the turn of {@code turnId} that is underway in this loop;
     * callable from any thread. The turn ends
     * {@link TurnOutcome.Status#CANCELLED} at the next point it can: a model
     * call in flight is aborted, running tools are told to stop, and no
     * further round starts. What the turn produced until then stays in the
     * conversation.
     *
     * <p>A turn that is not running here — waiting for a tool, or running
     * elsewhere — is not reached by this call. It is cancelled through its
     * journal, which every run and resume asks first.
     */
    void cancel(TurnId turnId);

    /** Lets go of what the loop holds; nothing for a loop that holds nothing. A turn underway is not waited for. */
    @Override
    default void close() {
    }
}
