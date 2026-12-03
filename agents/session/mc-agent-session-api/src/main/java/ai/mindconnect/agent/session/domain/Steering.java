package ai.mindconnect.agent.session.domain;

/** What became of a message said into a turn. */
public enum Steering {

    /**
     * The turn has not ended and took the message. It reads it before the model is asked again; if
     * it ends first, the message becomes the session's next turn — it is never lost.
     */
    ACCEPTED,

    /** The turn has ended: nothing happened, and the message is the caller's to say as a new turn. */
    TURN_NOT_RUNNING
}
