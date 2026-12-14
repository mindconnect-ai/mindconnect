package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreIngestionService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

import java.util.List;
import java.util.function.Supplier;

/**
 * Admin UI: what a host hands the admin UI: its runtime; the LLM configs and workflows as the caller may read
 * them and the vector store ingestion, which the host assembles; who calls and the request being answered; the
 * plugins' tools, which the runtime does not list; the host's own facts and what its extensions add.
 */
public record AdminUiInput(LocalManagementRuntime runtime, LlmConfigService llmConfigService,
                           WorkflowDataRepository workflowDataRepository,
                           VectorStoreIngestionService vectorStoreIngestionService, CurrentCaller currentCaller,
                           AdminRequest request, Supplier<List<PluginTool>> pluginTools, AdminHost host,
                           AdminExtensionInput extensionInput) {
}
