package ai.mindconnect.agent.management.attachment;

import java.util.Map;

import ai.mindconnect.agent.tool.domain.ToolCallScope;

/**
 * Runs the ingestion workflow a store's template names, for one file: one attached to a chat, or one taken into a
 * store. The host that has a workflow engine provides it; without one, a store that names a workflow cannot take
 * documents.
 */
public interface IngestionWorkflow {

    /**
     * Runs {@code workflowName} with {@code params} for whoever the current work runs for.
     *
     * @return the outcome as a line for people, a failed run's included
     * @throws IllegalStateException where the workflow is not stored
     */
    String run(String workflowName, Map<String, Object> params);

    /**
     * Runs {@code workflowName} with {@code params}, its tool steps on behalf of the chat's user and session, as
     * {@code scope} says.
     *
     * @throws IllegalStateException where the workflow is not stored or its run failed; the message says which
     */
    void runInSession(String workflowName, Map<String, Object> params, ToolCallScope scope);
}
