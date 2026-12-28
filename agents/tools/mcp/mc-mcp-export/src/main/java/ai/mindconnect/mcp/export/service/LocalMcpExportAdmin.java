package ai.mindconnect.mcp.export.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.port.in.McpExportAdmin;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;

/**
 * The exports of this process, changed by who may {@link AccessAction#MANAGE manage} them: whoever
 * puts a tool into an export lets every client of its users run it unasked, so that is not for
 * every user. Without an access guard the installation has one user, who may.
 */
public final class LocalMcpExportAdmin implements McpExportAdmin {

    private final McpExportRepository repository;
    private final Supplier<Optional<AccessGuard>> guard;
    private final McpExportToolPolicy policy;

    /**
     * @param guard the installation's access guard, if there is one, looked up at each call
     * @param tools the runtime's tools, asked what a saved export may name
     */
    public LocalMcpExportAdmin(McpExportRepository repository, Supplier<Optional<AccessGuard>> guard,
                               Supplier<ToolRegistry> tools) {
        this.repository = repository;
        this.guard = guard;
        this.policy = new McpExportToolPolicy(tools);
    }

    @Override
    public List<McpExportDefinition> all() {
        return repository.findAll().stream().filter(this::readable).toList();
    }

    @Override
    public Optional<McpExportDefinition> find(String name) {
        return repository.findByName(name).filter(this::readable);
    }

    @Override
    public void save(McpExportDefinition export) {
        requireManage(export.name());
        List<String> refused = policy.withoutWorkspace(export);
        if (!refused.isEmpty()) {
            throw new IllegalArgumentException("These tools work in a directory, and the export has no workspace: "
                    + String.join(", ", refused) + ". Give the export a workspace, or leave them out");
        }
        repository.save(export);
    }

    @Override
    public void delete(String name) {
        requireManage(name);
        repository.deleteByName(name);
    }

    private boolean readable(McpExportDefinition export) {
        return guard.get().map(found -> found.allows(AccessAction.READ, AccessResource.McpExport.of(export.name())))
                .orElse(true);
    }

    private void requireManage(String name) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, AccessResource.McpExport.of(name)));
    }
}
