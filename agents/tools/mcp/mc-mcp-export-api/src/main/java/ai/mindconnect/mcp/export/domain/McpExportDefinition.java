package ai.mindconnect.mcp.export.domain;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import ai.mindconnect.agent.loop.domain.ToolBinding;

/**
 * The tools one MCP endpoint of ours offers. Whoever puts a tool here allows it for every client of the
 * export's users: a call runs without a question from the server, so a tool that must ask first has no
 * place in it.
 *
 * @param name  what the endpoint is served under, so it is part of an address: lower-case letters, digits,
 *              {@code -} and {@code _}
 * @param tools the tools as the clients see them, each bound as an agent would bind it
 */
public record McpExportDefinition(String name, String description, List<ToolBinding> tools,
                                  McpExportWorkspace workspace) {

    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,62}");

    public McpExportDefinition {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("An MCP export's name '" + name + "' must be lower-case letters, "
                    + "digits, '-' or '_', start with a letter or digit, at most 63 characters");
        }
        Objects.requireNonNull(description, "description");
        tools = List.copyOf(tools);
        Objects.requireNonNull(workspace, "workspace");
    }
}
