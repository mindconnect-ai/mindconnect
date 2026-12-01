package ai.mindconnect.agent.loop.domain;

/**
 * What a rule says about a tool, from the weakest to the strongest: of several rules that cover a
 * tool the strongest holds ({@link PermissionRule#effectOf}), so the order of the constants is the rule.
 */
public enum PermissionEffect {

    /** Offered and run without asking. */
    ALLOW,

    /** Offered; every call waits for the user's approval unless the session remembers one. */
    ASK,

    /**
     * Offered; every call waits for the user's approval, and no remembered one counts: an answer
     * "allow always" lets this one call run and is not remembered. For what a company wants a person
     * to look at each time, whatever a developer allowed for good.
     */
    ASK_EVERY_TIME,

    /** Not offered at all: the model does not learn the tool exists. */
    DENY
}
