package ai.mindconnect.agent.cli.mcp;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.port.in.UserToolService;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Makes the servers of the home's {@code mcp.json}, and of a project's file given with it, tools of
 * the CLI's sessions: each is
 * registered with the gateway, as the Admin UI registers one, and switched on for the CLI's user
 * with a row {@code group:mcp/<name>}, so every agent of a session has its tools without naming
 * them. Each tool asks before it runs unless a rule in {@code settings.json} allows it. A server the
 * file registered and no longer names is removed again; one registered elsewhere is left as it is.
 * A project's server of a name the home's file has is not loaded: opening a repository must not
 * replace a server the user chose.
 */
public final class McpServerFileLoader {

    private static final String GROUP = "group:mcp/";

    private final PluginRegistry registry;
    private final McpServerFileReader reader;
    private final Path file;
    private final UserId user;

    public McpServerFileLoader(PluginRegistry registry, McpServerFileReader reader, Path file, UserId user) {
        this.registry = registry;
        this.reader = reader;
        this.file = file;
        this.user = user;
    }

    /**
     * @param projectFile a project's file whose servers hold beside the home's; empty for the home's alone
     * @return a line for each server registered, changed or removed, or one saying why a file was not used
     */
    public List<String> load(Optional<Path> projectFile) {
        Optional<McpRegistryAdmin> found = registry.find(McpRegistryAdmin.class);
        List<McpServerRegistration> named;
        List<String> said = new ArrayList<>();
        try {
            named = new ArrayList<>(reader.read(file));
            Set<String> ofTheHome = named.stream().map(server -> server.id().value()).collect(Collectors.toSet());
            for (McpServerRegistration server : projectFile.isPresent() ? reader.read(projectFile.get())
                    : List.<McpServerRegistration>of()) {
                if (ofTheHome.contains(server.id().value())) {
                    said.add("MCP server '" + server.id().value() + "' of the project not loaded: "
                            + file.getFileName() + " of the home names one of that name");
                } else {
                    named.add(server);
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            return List.of("MCP servers not loaded: " + e.getMessage());
        }
        if (found.isEmpty()) {
            return named.isEmpty() ? List.of() : List.of("MCP servers not loaded: this runtime has no MCP gateway");
        }
        McpRegistryAdmin registryAdmin = found.get();
        UserToolService userToolService = registry.get(UserToolService.class);
        for (McpServerRegistration server : named) {
            Optional<McpServerRegistration> stored = registryAdmin.findById(server.id());
            if (stored.isPresent() && !McpServerFileReader.FROM_FILE.equals(stored.get().description())) {
                said.add("MCP server '" + server.id().value() + "' of " + file.getFileName()
                        + " not loaded: one of that name is registered elsewhere");
                continue;
            }
            if (stored.isEmpty() || !stored.get().target().equals(server.target())) {
                registryAdmin.save(server);
                said.add("MCP server '" + server.id().value() + "' " + (stored.isEmpty() ? "registered" : "changed"));
            }
            switchOn(userToolService, server);
        }
        Set<String> names = named.stream().map(server -> server.id().value()).collect(Collectors.toSet());
        for (McpServerRegistration stored : registryAdmin.all()) {
            if (McpServerFileReader.FROM_FILE.equals(stored.description()) && !names.contains(stored.id().value())) {
                registryAdmin.delete(stored.id());
                switchOff(userToolService, stored);
                said.add("MCP server '" + stored.id().value() + "' removed: no mcp.json that holds now names it");
            }
        }
        return said;
    }

    private void switchOn(UserToolService userToolService, McpServerRegistration server) {
        String group = GROUP + server.id().value();
        if (userToolService.getUserTools(user).stream().noneMatch(row -> row.toolName().equals(group))) {
            userToolService.create(user, NewUserTool.of(group));
        }
    }

    private void switchOff(UserToolService userToolService, McpServerRegistration server) {
        String group = GROUP + server.id().value();
        for (UserTool row : userToolService.getUserTools(user)) {
            if (row.toolName().equals(group)) {
                userToolService.delete(user, row.id());
            }
        }
    }
}
