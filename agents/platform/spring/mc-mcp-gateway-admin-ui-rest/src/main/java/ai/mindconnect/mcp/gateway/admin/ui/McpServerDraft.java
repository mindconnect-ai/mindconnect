package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.common.TestOnly;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;

/**
 * What is in the form right now — text, not domain.
 *
 * <p>A {@link McpServerRegistration} refuses to exist without an id, a prefix
 * and a valid target; this record does not, so a rejected form can be shown
 * again exactly as it was submitted.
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
                registration.id().value(),   // a draft holds text, not the domain value
                registration.displayName(),
                registration.description(),
                registration.enabled(),
                registration.toolNamePrefix(),
                mcpTargetForm.toJson(registration.target()));
    }

    /** The same draft with an id filled in — used where the id comes from the URL. */
    @TestOnly
    McpServerDraft withId(String value) {
        return new McpServerDraft(value, displayName, description, enabled, toolNamePrefix, targetJson);
    }
}
