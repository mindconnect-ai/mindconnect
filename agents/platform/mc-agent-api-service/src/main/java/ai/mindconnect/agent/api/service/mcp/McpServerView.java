package ai.mindconnect.agent.api.service.mcp;

import java.time.Instant;

import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;

/**
 * A registered MCP server, read and written in one shape. {@code toolNamePrefix} becomes part of every tool name
 * the server offers and is fixed once the server is registered, since agents bind those names. {@code id} and
 * {@code updatedAt} are the store's and ignored in a body.
 */
public record McpServerView(String id, String displayName, String description, Boolean enabled,
                            String toolNamePrefix, McpTargetView target, Instant updatedAt) {

    static McpServerView of(McpServerRegistration registration) {
        return new McpServerView(registration.id().value(), registration.displayName(), registration.description(),
                registration.enabled(), registration.toolNamePrefix(), McpTargetView.of(registration.target()),
                registration.updatedAt());
    }
}
