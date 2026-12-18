package ai.mindconnect.agent.tools.mcp;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;

/**
 * An MCP server a program names in code, for {@link McpToolResolver}: its id,
 * which is also the head of its tools' names ({@code fs} makes the server's
 * {@code read_file} the tool {@code fs_read_file}), and how to reach it. A
 * thin face of the gateway's own {@link McpServerRegistration}, which it holds.
 *
 * @param registration the registration the gateway starts or reaches the server from
 */
public record McpServer(McpServerRegistration registration) {

    /** A server this machine starts as a process, talking over stdio — {@code "npx", "-y", "<package>", …}. */
    public static McpServer process(String id, String... command) {
        return of(id, new McpTarget.Process(List.of(command), Map.of()));
    }

    /** A server somebody else runs, reached over streamable HTTP; https, or http on localhost. */
    public static McpServer http(String id, String url) {
        return of(id, new McpTarget.Http(URI.create(url), Map.of()));
    }

    /** This process server with one more environment variable for its process. */
    public McpServer withEnvironment(String name, String value) {
        if (!(registration.target() instanceof McpTarget.Process process)) {
            throw new IllegalStateException("only a process server has environment variables: " + registration.id());
        }
        return of(registration.id().value(), new McpTarget.Process(process.command(), with(process.env(), name, value)));
    }

    /** This http server with one more header sent on every request — a token, say. */
    public McpServer withHeader(String name, String value) {
        if (!(registration.target() instanceof McpTarget.Http http)) {
            throw new IllegalStateException("only an http server has headers: " + registration.id());
        }
        return of(registration.id().value(), new McpTarget.Http(http.url(), with(http.headers(), name, value)));
    }

    private static Map<String, String> with(Map<String, String> entries, String name, String value) {
        Map<String, String> more = new LinkedHashMap<>(entries);
        more.put(name, value);
        return more;
    }

    private static McpServer of(String id, McpTarget target) {
        return new McpServer(new McpServerRegistration(McpServerId.of(id), id, null, true, id, target, null));
    }
}
