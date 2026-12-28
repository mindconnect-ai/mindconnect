package ai.mindconnect.mcp.export.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The exports a caller may {@link AccessAction#USE use}. One they may not use answers as one that
 * is not there, so that nothing tells it exists; without an access guard every caller may.
 */
final class McpExportAccess {

    private final PluginRegistry registry;

    /** @param registry holds the exports and, if the installation guards access, its guard, asked at each call */
    McpExportAccess(PluginRegistry registry) {
        this.registry = registry;
    }

    /** @throws UnknownMcpExportException where no export of the name is there for the caller */
    McpExportDefinition usableBy(UserId caller, String name) {
        return registry.get(McpExportRepository.class).findByName(name)
                .filter(export -> registry.find(AccessGuard.class)
                        .map(guard -> guard.allows(caller, AccessAction.USE, AccessResource.McpExport.of(name)))
                        .orElse(true))
                .orElseThrow(() -> new UnknownMcpExportException(name));
    }
}
