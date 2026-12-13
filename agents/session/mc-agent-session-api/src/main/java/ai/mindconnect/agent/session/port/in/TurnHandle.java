package ai.mindconnect.agent.session.port.in;

import java.time.Duration;
import java.util.List;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;

/**
 * One turn of a session, held by whoever opened the session: it is watched, answered, steered and
 * cancelled here without naming it each time. A {@link SessionHandle} hands it out
 * ({@link SessionHandle#submit}, {@link SessionHandle#findTurn}, {@link SessionHandle#findUnfinishedTurn});
 * every method hands on to the {@link TurnService} of that handle, naming this turn.
 *
 * <p>It is the session handle's: a listener put on the turn here is let go when the session handle is
 * closed, and once it is closed each method that works on the turn throws
 * {@link IllegalStateException}, all but {@link #turnId}. Where the session handle asks before a
 * change, as a managed one asks the access policy, so does each method here that changes the turn.
 */
public interface TurnHandle {

    /** The id of the turn; works on a closed handle too. */
    TurnId turnId();

    /**
     * The turn as it stands now, as {@link TurnService#findTurn} reads it.
     *
     * @throws IllegalStateException if the turn is no longer known, such as after its session was deleted
     */
    Turn getTurn();

    /** What the turn has written into its session so far, as {@link TurnService#getMessages} reads it. */
    List<TurnMessage> getMessages();

    /** As {@link TurnService#awaitStandstill(TurnId)}: waits until the turn stands still and returns it then. */
    Turn awaitStandstill();

    /** As {@link TurnService#awaitStandstill(TurnId, Duration)}: {@link #awaitStandstill()} for at most {@code timeout}. */
    Turn awaitStandstill(Duration timeout);

    /**
     * Hears the turn, as {@link TurnService#listen} says, until the subscription is closed, the turn
     * ends or the session handle is closed.
     */
    Subscription listen(TurnListener listener);

    /** As {@link TurnService#cancel}: tells this turn to stop, without waiting; also one that stands in line. */
    void cancel();

    /**
     * As {@link TurnService#steer}: says {@code content} into the turn, which takes it up before the
     * model is asked again.
     *
     * @return {@link Steering#TURN_NOT_RUNNING} when the turn has ended and nothing happened
     */
    Steering steer(List<ContentPart> content);

    /** As {@link TurnService#submitResume(TurnId, List)}: answers what the turn asks, without waiting. */
    AnswerDelivery submitResume(List<InterruptionAnswer> answers);

    /**
     * As {@link TurnService#resume(TurnId, List)}: answers what the turn asks and waits until it stands
     * still again.
     */
    Turn resume(List<InterruptionAnswer> answers);
}
