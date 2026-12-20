package ai.mindconnect.agent.cli.mcp;

import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the MCP servers of a file in the shape other coding harnesses use,
 * {@code {"mcpServers": {"<name>": {…}}}}: a server this machine starts has a {@code command}, its
 * {@code args} and {@code env}; one reached over HTTP a {@code url} and {@code headers}. The name is
 * the head of its tools' names. {@code ${NAME}} in a value is the environment variable of that name,
 * so a token stays out of the file; the gateway refuses a placeholder it would have to keep.
 */
public final class McpServerFileReader {

    /** What a registration read from the file says it is, so it can be told from one made elsewhere. */
    public static final String FROM_FILE = "From the CLI's mcp.json";

    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)}");

    private final ObjectMapper mapper;
    private final UnaryOperator<String> environment;

    /** @param environment the value of an environment variable by name, {@code null} for none */
    public McpServerFileReader(ObjectMapper mapper, UnaryOperator<String> environment) {
        this.mapper = mapper;
        this.environment = environment;
    }

    /**
     * The servers of the file, in its order; none when there is no file.
     *
     * @throws IllegalArgumentException naming the file and the server, when one is not as described
     * @throws IOException              when the file cannot be read or is no JSON
     */
    public List<McpServerRegistration> read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        JsonNode servers = mapper.readTree(file.toFile()).path("mcpServers");
        List<McpServerRegistration> read = new ArrayList<>();
        for (Map.Entry<String, JsonNode> server : servers.properties()) {
            try {
                read.add(new McpServerRegistration(McpServerId.of(server.getKey()), server.getKey(), FROM_FILE, true,
                        server.getKey(), target(server.getValue()), null));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(file + ", server '" + server.getKey() + "': " + e.getMessage(), e);
            }
        }
        return read;
    }

    private McpTarget target(JsonNode server) {
        if (server.hasNonNull("url")) {
            return new McpTarget.Http(URI.create(expanded(server.get("url").asText())), strings(server.path("headers")));
        }
        if (!server.hasNonNull("command")) {
            throw new IllegalArgumentException("needs a command to start or a url to reach");
        }
        List<String> command = new ArrayList<>();
        command.add(expanded(server.get("command").asText()));
        server.path("args").forEach(arg -> command.add(expanded(arg.asText())));
        return new McpTarget.Process(command, strings(server.path("env")));
    }

    private Map<String, String> strings(JsonNode object) {
        Map<String, String> values = new LinkedHashMap<>();
        object.properties().forEach(entry -> values.put(entry.getKey(), expanded(entry.getValue().asText())));
        return values;
    }

    private String expanded(String value) {
        Matcher variable = VARIABLE.matcher(value);
        StringBuilder out = new StringBuilder();
        while (variable.find()) {
            String set = environment.apply(variable.group(1));
            if (set == null) {
                throw new IllegalArgumentException("the environment variable " + variable.group(1) + " is not set");
            }
            variable.appendReplacement(out, Matcher.quoteReplacement(set));
        }
        return variable.appendTail(out).toString();
    }
}
