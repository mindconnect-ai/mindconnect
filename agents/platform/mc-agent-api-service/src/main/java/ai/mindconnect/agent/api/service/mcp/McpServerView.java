package ai.mindconnect.agent.api.service.mcp;

import java.time.Instant;

import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;

/**
 * A registered MCP server, read and written in one shape. {@code toolNamePrefix} becomes part of every tool name
 * the server offers and is fixed once the server is registered, since agents bind those names. {@code toolCount}
 * is how many tools the gateway offers of it now, null where no gateway runs. {@code id}, {@code updatedAt} and
 * {@code toolCount} are the application's and ignored in a body.
 */
public record McpServerView(String id, String displayName, String description, Boolean enabled,
                            String toolNamePrefix, McpTargetView target, Instant updatedAt, Integer toolCount) {

    static McpServerView of(McpServerRegistration registration, Integer toolCount) {
        return new McpServerView(registration.id().value(), registration.displayName(), registration.description(),
                registration.enabled(), registration.toolNamePrefix(), McpTargetView.of(registration.target()),
                registration.updatedAt(), toolCount);
    }
}
