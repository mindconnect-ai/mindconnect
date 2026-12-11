package ai.mindconnect.mcp.gateway.domain;

/**
 * Where the host's UI opens the dialog of who may use an MCP server. A bean of it exists only while a host
 * serves that dialog, so the MCP screens offer an "Access" button where there is one, without depending on
 * the module that serves it.
 *
 * @param path the dialog's path without the server: the server's display name, the name its tools' grants
 *             are checked against, is appended as the last segment
 */
public record McpServerAccessDialog(String path) {
}
