package ai.mindconnect.agent.api.rest.dto;

/**
 * The body of every {@code 409 Conflict}.
 *
 * @param error           what is in the way, for a person
 * @param code            the same for a program
 * @param expectedVersion the version the request was made from; {@code null} but for {@link Code#STALE_VERSION}
 * @param storedVersion   the version stored now; {@code null} but for {@link Code#STALE_VERSION}
 */
public record ConflictJson(String error, Code code, Long expectedVersion, Long storedVersion) {

    /** What a request runs into. */
    public enum Code {
        /** Somebody saved it since the client read it; nothing was written. */
        STALE_VERSION,
        /** Another one has the name already. */
        NAME_TAKEN,
        /** It comes from the application's configuration and is changed there. */
        READ_ONLY,
        /** The messages belong to a turn that has not ended: cancel the turn first. */
        UNFINISHED_TURN,
        /**
         * The question is of another kind than the answer — a reply in words to an approval, a
         * decision to a question — and stays open.
         */
        WRONG_KIND
    }
}
