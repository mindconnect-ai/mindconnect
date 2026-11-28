package ai.mindconnect.agent.capabilities.domain;

import java.util.List;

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

    /** Every call of the tool waits for a person to allow it. */
    public static PermissionRule ask(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ASK);
    }

    /** The tool is not offered: the model does not learn it exists. */
    public static PermissionRule deny(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.DENY);
    }

    public boolean covers(String name) {
        return ANY.equals(toolName) || toolName.equals(name);
    }

    /**
     * What the rules say about a tool: the first rule that covers it decides,
     * so a narrower rule goes before a wider one; {@code unruled} when none
     * does.
     */
    public static PermissionEffect effectOf(List<PermissionRule> rule, String toolName, PermissionEffect unruled) {
        return rule.stream().filter(each -> each.covers(toolName)).map(PermissionRule::effect).findFirst()
                .orElse(unruled);
    }
}
