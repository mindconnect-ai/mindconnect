package ai.mindconnect.agent.loop.domain;

/**
 * One rule about one tool: whether it is offered and runs, waits for a
 * person, or is not there at all. The same rule for a bare loop and for a
 * session — where a session's rules come from is the session's business.
 *
 * <p>A {@code *} in the name stands for any run of characters, so {@code fs_*} covers every tool of the
 * MCP server whose tools carry the prefix {@code fs}, as one rule rather than one per tool.
 *
 * @param toolName the tool's name — never a name a binding shows it under — or {@link #ANY} for every tool
 */
public record PermissionRule(String toolName, PermissionEffect effect) {

    public static final String ANY = "*";

    /** The tool is offered and runs without asking. */
    public static PermissionRule allow(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ALLOW);
    }

    /** Every call of the tool waits for a person to allow it; no approval remembered for the session counts. */
    public static PermissionRule ask(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.ASK);
    }

    /** The tool is not offered: the model does not learn it exists. */
    public static PermissionRule deny(String toolName) {
        return new PermissionRule(toolName, PermissionEffect.DENY);
    }

    public boolean covers(String name) {
        return toolName.indexOf('*') < 0 ? toolName.equals(name) : matchesPattern(name);
    }

    private boolean matchesPattern(String name) {
        String[] parts = toolName.split("\\*", -1);
        if (!name.startsWith(parts[0])) {
            return false;
        }
        int from = parts[0].length();
        for (int i = 1; i < parts.length - 1; i++) {
            int at = name.indexOf(parts[i], from);
            if (at < 0) {
                return false;
            }
            from = at + parts[i].length();
        }
        String last = parts[parts.length - 1];
        return name.length() - last.length() >= from && name.endsWith(last);
    }
}
