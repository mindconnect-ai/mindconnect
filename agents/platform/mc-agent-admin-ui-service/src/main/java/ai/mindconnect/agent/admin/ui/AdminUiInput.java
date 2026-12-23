package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.namespace.access.check.ReadCheckedWorkflowRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

import java.util.List;
import java.util.function.Supplier;

/**
 * Admin UI: what a host hands the admin UI: its runtime; the LLM configs and workflows as the caller may read
 * them, which the host assembles; the request being answered; the
 * plugins' tools, which the runtime does not list; the host's own facts and what its extensions add.
 */
public record AdminUiInput(LocalManagementRuntime runtime, LlmConfigService llmConfigService,
                           WorkflowDataRepository workflowDataRepository,
                           AdminRequest request, Supplier<List<PluginTool>> pluginTools, AdminHost host,
                           AdminExtensionInput extensionInput) {

    /** The input of a host whose runtime was installed in {@code registry}: what the caller may read, checked. */
    public static AdminUiInput of(LocalManagementRuntime runtime, PluginRegistry registry, AdminRequest request,
                                  AdminHost host, AdminExtensionInput extensionInput) {
        return new AdminUiInput(runtime, ReadCheckedLlmConfigService.of(registry),
                ReadCheckedWorkflowRepository.of(registry), request, () -> registry.all(PluginTool.class), host,
                extensionInput);
    }
}
