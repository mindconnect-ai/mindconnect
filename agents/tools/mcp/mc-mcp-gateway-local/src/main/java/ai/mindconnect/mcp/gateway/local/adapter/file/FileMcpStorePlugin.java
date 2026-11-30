package ai.mindconnect.mcp.gateway.local.adapter.file;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.local.port.out.McpStoreFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * The MCP registrations and what was discovered of each server, as files under the data directory:
 * {@code <data>/<namespace>/system/mcp-servers} and {@code mcp-schema-cache}, where a server keeps them too.
 */
public final class FileMcpStorePlugin implements Plugin {

    /** The installation's data directory: the key every store on files of an installation reads. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    @Override
    public String name() {
        return "mcp-store-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(McpStoreFactory.class,
                () -> new FileMcpStoreFactory(registry.setting(DATA_DIRECTORY), registry.get(JsonMapperFactory.class)));
    }
}
