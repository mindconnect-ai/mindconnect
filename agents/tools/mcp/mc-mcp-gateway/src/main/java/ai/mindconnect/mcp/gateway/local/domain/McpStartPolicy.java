package ai.mindconnect.mcp.gateway.local.domain;

/**
 * Which kinds of MCP server this installation starts on its own machine.
 *
 * <p>A {@code process} target runs a command with the rights of this server;
 * a {@code docker} target runs a container through its container runtime,
 * which — with a flag like {@code --privileged} or a mount of {@code /} — is
 * the same thing. Registering asks for a login, not an admin role, so whoever
 * can sign in could run anything. Whether these targets start is therefore a
 * decision of the installation, not of a registration. An {@code http}
 * target starts nothing here and needs no permission.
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
