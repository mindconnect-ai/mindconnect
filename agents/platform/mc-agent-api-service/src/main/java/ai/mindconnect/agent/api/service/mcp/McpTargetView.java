package ai.mindconnect.agent.api.service.mcp;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.mcp.gateway.domain.McpTarget;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Where an MCP server runs, read and written in one shape: {@code type} {@code docker} ({@code image},
 * {@code mounts}, {@code env}, {@code runFlags}, {@code command}), {@code process} ({@code command}, {@code env})
 * or {@code http} ({@code url}, {@code headers}). The values of {@code env} and {@code headers} may carry a token:
 * they are answered as {@link #MASK}, and a value sent back as the mask keeps the stored one, as long as the target
 * still goes where the stored one does: a stored token is never sent to another image, command or URL.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record McpTargetView(String type, String image, List<McpTarget.Mount> mounts, Map<String, String> env,
                            List<String> runFlags, List<String> command, String url, Map<String, String> headers) {

    public static final String MASK = "***";

    /** A stored target, its secrets masked. */
    static McpTargetView of(McpTarget target) {
        return of(target, true);
    }

    /** A target a public catalog proposes: nothing in it is anybody's secret, so its values show. */
    static McpTargetView ofCatalog(McpTarget target) {
        return of(target, false);
    }

    private static McpTargetView of(McpTarget target, boolean masking) {
        return switch (target) {
            case McpTarget.Docker docker -> new McpTargetView("docker", docker.image(), docker.mounts(),
                    masking ? masked(docker.env()) : docker.env(), docker.runFlags(), docker.command(), null, null);
            case McpTarget.Process process -> new McpTargetView("process", null, null,
                    masking ? masked(process.env()) : process.env(), null, process.command(), null, null);
            case McpTarget.Http http -> new McpTargetView("http", null, null, null, null, null,
                    http.url().toString(), masking ? masked(http.headers()) : http.headers());
        };
    }

    /** The target this describes; {@code stored} is the server's current one, whose secrets a mask stands for. */
    McpTarget toTarget(McpTarget stored) {
        return switch (type == null ? "" : type) {
            case "docker" -> new McpTarget.Docker(image, mounts, unmasked(env, receiving(stored)), runFlags, command);
            case "process" -> new McpTarget.Process(command, unmasked(env, receiving(stored)));
            case "http" -> new McpTarget.Http(uri(), unmasked(headers, receiving(stored)));
            default -> throw new IllegalArgumentException(
                    "A target needs a type: docker, process or http");
        };
    }

    /** The stored target if this one goes where it does, else none: only then may a mask stand for its secrets. */
    private McpTarget receiving(McpTarget stored) {
        boolean same = switch (stored) {
            case null -> false;
            case McpTarget.Docker docker -> "docker".equals(type) && docker.image().equals(image);
            case McpTarget.Process process -> "process".equals(type) && process.command().equals(command);
            case McpTarget.Http http -> "http".equals(type) && http.url().toString().equals(url);
        };
        return same ? stored : null;
    }

    private URI uri() {
        try {
            return url == null ? null : new URI(url);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("The url of the target is not a URL: " + e.getMessage(), e);
        }
    }

    private static Map<String, String> masked(Map<String, String> secrets) {
        Map<String, String> shown = new LinkedHashMap<>();
        secrets.keySet().forEach(name -> shown.put(name, MASK));
        return shown;
    }

    private static Map<String, String> unmasked(Map<String, String> submitted, McpTarget stored) {
        Map<String, String> kept = secretsOf(stored);
        Map<String, String> values = new LinkedHashMap<>();
        if (submitted != null) {
            submitted.forEach((name, value) -> {
                if (!MASK.equals(value)) {
                    values.put(name, value);
                } else if (kept.containsKey(name)) {
                    values.put(name, kept.get(name));
                } else {
                    throw new IllegalArgumentException("\"" + name + "\" is masked, and the server stores no value for it "
                            + "that may go to this target");
                }
            });
        }
        return values;
    }

    private static Map<String, String> secretsOf(McpTarget stored) {
        return switch (stored) {
            case null -> Map.of();
            case McpTarget.Docker docker -> docker.env();
            case McpTarget.Process process -> process.env();
            case McpTarget.Http http -> http.headers();
        };
    }
}
