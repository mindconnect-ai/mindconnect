package ai.mindconnect.agent.loop.domain;

/**
 * Why a turn failed, in a form a caller can act on: whether to wait and try again, tell an
 * administrator that a model is not configured, or report a fault. The {@link #message} is what
 * the turn keeps as its error and what a person reads.
 *
 * @param kind    what went wrong, as far as the runtime can tell
 * @param message what went wrong, for a person
 */
public record TurnFailure(Kind kind, String message) {

    /**
     * What went wrong, as far as the runtime can tell. Only what the code can set is here: a kind
     * is added once something reports it.
     */
    public enum Kind {

        /** The provider refused the model call for its rate limit (HTTP 429): trying later may succeed. */
        RATE_LIMITED,

        /**
         * The provider could not serve the model call for now — overloaded or a server error the
         * model adapter calls transient, after the retries and fallbacks the model config has.
         */
        MODEL_UNAVAILABLE,

        /** The model the agent names is not configured where the turn ran. */
        MODEL_NOT_CONFIGURED,

        /**
         * The turn was asked for its answer as a value of a type and ended without giving one that
         * fits, also after being reminded once; its last answer is the text it gave instead.
         */
        ANSWER_NOT_GIVEN,

        /**
         * Anything the runtime does not tell apart: a provider error that is no rate limit or
         * overload (a rejected key among them), a fault in the runtime. Also what a stored
         * failure without a kind reads back as.
         */
        OTHER
    }
}
