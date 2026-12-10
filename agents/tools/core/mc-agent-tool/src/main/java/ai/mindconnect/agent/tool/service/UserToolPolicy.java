package ai.mindconnect.agent.tool.service;

import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.out.ToolRepository;

/**
 * Which tools a user may add to their own chats. A tool an admin gave the agent is the admin's
 * decision; one a user brings along is only one the namespace's admins let users add — in the tool
 * settings ({@link ToolSettings#usersMayAdd()}), else the tools of {@link #DEFAULT} that read and
 * change nothing: nothing that writes, sends, deletes or runs code, no MCP tool, no workflow.
 */
@FunctionalInterface
public interface UserToolPolicy {

    /** What users may add where the namespace's admins did not say otherwise: tools that only read. */
    Set<String> DEFAULT = Set.of("get_current_datetime", "web_search", "web_read",
            "file_read", "file_list", "glob", "grep",
            "read_document", "read_document_section", "document_outline", "document_sections",
            "document_file_read", "grep_document",
            "vector_search",
            "mail_folders", "mail_list", "mail_read",
            "calendar_calendars", "calendar_events", "calendar_read");

    /** Whether a user may add the tool the registry knows as {@code toolName}. */
    boolean allows(String toolName);

    /** The tool settings of the namespace a call works in, and {@link #DEFAULT} where they say nothing. */
    static UserToolPolicy of(Supplier<Optional<ToolRepository>> settings) {
        return toolName -> {
            Boolean said = settings.get().map(repository -> repository.getSettings(toolName).usersMayAdd()).orElse(null);
            return said != null ? said : DEFAULT.contains(toolName);
        };
    }
}
