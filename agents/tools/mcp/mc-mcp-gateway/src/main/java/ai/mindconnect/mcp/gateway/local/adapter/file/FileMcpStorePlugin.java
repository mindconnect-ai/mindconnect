package ai.mindconnect.mcp.gateway.local.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.port.out.McpStoreFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * The MCP registrations and what was discovered of each server, as files under the data directory:
 * {@code <data>/<namespace>/system/mcp-servers} and {@code mcp-schema-cache}, where a server keeps them too.
 */
public final class FileMcpStorePlugin implements Plugin {


    @Override
    public String name() {
        return "mcp-store-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(McpStoreFactory.class,
                () -> new FileMcpStoreFactory(registry.setting(SharedSetting.DATA_DIRECTORY), registry.get(JsonMapperFactory.class)));
    }
}
