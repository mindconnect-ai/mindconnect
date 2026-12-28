package ai.mindconnect.mcp.export.domain;

/** No export of that name in the namespace. */
public final class UnknownMcpExportException extends RuntimeException {

    public UnknownMcpExportException(String name) {
        super("No MCP export named '" + name + "'");
    }
}
