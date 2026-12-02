package ai.mindconnect.agent.loop.domain;

/**
 * What a rule says about a tool, from the weakest to the strongest: of several rules that cover a
 * tool the strongest holds ({@code ToolPermission}), so the order of the constants is the rule.
 */
public enum PermissionEffect {

    /** Offered and run without asking. */
    ALLOW,

    /** Offered; every call waits for the user's approval, and no approval remembered for the session counts. */
    ASK,

    /** Not offered at all: the model does not learn the tool exists. */
    DENY
}
