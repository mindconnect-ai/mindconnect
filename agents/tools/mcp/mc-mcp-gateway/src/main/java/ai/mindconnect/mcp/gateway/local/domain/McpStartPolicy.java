package ai.mindconnect.mcp.gateway.local.domain;

/**
 * Which kinds of MCP server this installation starts on its own machine.
 *
 * <p>A {@code process} or {@code docker} target can run anything with the
 * rights of this server, and registering asks only for a login, so whether
 * they start is the installation's decision. An {@code http} target needs no
 * permission.
 *
 * @param allowProcess whether {@code process} targets start
 * @param allowDocker  whether {@code docker} targets start
 */
public record McpStartPolicy(boolean allowProcess, boolean allowDocker) {

    public static final String ALLOW_PROCESS = "mindconnect.mcp.allow-process";
    public static final String ALLOW_DOCKER = "mindconnect.mcp.allow-docker";

    /** Both allowed — a single-user installation, or a test. */
    public static McpStartPolicy allowAll() {
        return new McpStartPolicy(true, true);
    }
}
