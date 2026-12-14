package ai.mindconnect.agent.management.attachment;

import java.util.Map;

import ai.mindconnect.agent.tool.domain.ToolCallScope;

/**
 * Runs the ingestion workflow a chat's store template names, for one attached file. The host that has a workflow
 * engine provides it; without one, a store that names a workflow cannot take documents.
 */
public interface IngestionWorkflow {

    /**
     * Runs {@code workflowName} with {@code params}, its tool steps on behalf of the chat's user and session, as
     * {@code scope} says.
     *
     * @throws IllegalStateException where the workflow is not stored or its run failed; the message says which
     */
    void runInSession(String workflowName, Map<String, Object> params, ToolCallScope scope);
}
