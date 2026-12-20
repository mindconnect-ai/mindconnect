package ai.mindconnect.agent.session.directory;

import ai.mindconnect.agent.loop.domain.PermissionRule;

/**
 * A shell command the user wants run around the calls of some tools, as {@code settings.json} names
 * it under {@code hooks}.
 *
 * @param tool    the tool's name, with {@code *} for any run of characters as in a permission rule
 * @param command what the shell is given
 */
record CommandHook(String tool, String command) {

    boolean covers(String toolName) {
        return PermissionRule.allow(tool).covers(toolName);
    }
}
