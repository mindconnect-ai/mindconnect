package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.common.TestOnly;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;

/**
 * MCP gateway admin UI: the registration form's content as text, so a rejected form can be shown
 * again exactly as submitted.
 */
record McpServerDraft(
        String id,
        String displayName,
        String description,
        boolean enabled,
        String toolNamePrefix,
        String targetJson
) {

    static McpServerDraft empty(McpTargetForm mcpTargetForm) {
        return new McpServerDraft("", "", "", true, "", mcpTargetForm.toJson(null));
    }

    static McpServerDraft of(McpServerRegistration registration, McpTargetForm mcpTargetForm) {
        return new McpServerDraft(
                registration.id().value(),
                registration.displayName(),
                registration.description(),
                registration.enabled(),
                registration.toolNamePrefix(),
                mcpTargetForm.toJson(registration.target()));
    }

    @TestOnly
    McpServerDraft withId(String value) {
        return new McpServerDraft(value, displayName, description, enabled, toolNamePrefix, targetJson);
    }
}
