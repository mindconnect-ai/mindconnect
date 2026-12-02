package ai.mindconnect.agent.loop.domain;

/**
 * One rule about one tool: whether it is offered and runs, waits for a
 * person, or is not there at all. The same rule for a bare loop and for a
 * session — where a session's rules come from is the session's business.
 *
 * @param toolName the tool's name, or {@link #ANY} for every tool
 */
public record PermissionRule(String toolName, PermissionEffect effect) {

    public static final String ANY = "*";

    /** The tool is offered and runs without asking. */
    public static PermissionRule allow(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ALLOW);
    }

    /** Every call of the tool waits for a person to allow it, unless an approval for good is remembered. */
    public static PermissionRule ask(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ASK);
    }

    /**
     * Every call of the tool waits for a person, also after they answered "allow always": no
     * remembered approval counts. Beats {@link #ask} and {@link #allow} for the same tool.
     */
    public static PermissionRule askEveryTime(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ASK_EVERY_TIME);
    }

    /** The tool is not offered: the model does not learn it exists. */
    public static PermissionRule deny(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.DENY);
    }

    public boolean covers(String name) {
        return ANY.equals(toolName) || toolName.equals(name);
    }
}
