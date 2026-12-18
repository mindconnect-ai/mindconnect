package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.WorkflowDefinitionRegistry;
import ai.mindconnect.workflow.util.ResourceUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A {@link WorkflowDefinitionRegistry} that lazily loads workflow definitions
 * from {@code <baseDir>/<workflowId>.json} on the classpath, parsing each file
 * once; programmatically put definitions take precedence.
 */
public class JacksonWorkflowDefinitionRegistry implements WorkflowDefinitionRegistry {

    private final Map<String, WorkflowData> cache = new LinkedHashMap<>();
    private final JacksonWorkflowSerializer serializer;
    private final String baseDir;

    public JacksonWorkflowDefinitionRegistry(JacksonWorkflowSerializer serializer) {
        this(serializer, "/workflows");
    }

    /**
     * @param baseDir    classpath-relative directory, e.g. {@code /workflows}
     */
    public JacksonWorkflowDefinitionRegistry(JacksonWorkflowSerializer serializer, String baseDir) {
        this.serializer = serializer;
        this.baseDir = baseDir.endsWith("/") ? baseDir.substring(0, baseDir.length() - 1) : baseDir;
    }

    @Override
    public WorkflowData getWorkflowDefinition(String workflowId) {
        WorkflowData cached = cache.get(workflowId);
        if (cached != null) return cached;

        String resourcePath = baseDir + "/" + workflowId + ".json";
        try {
            String content = ResourceUtil.readFromClasspath(resourcePath);
            WorkflowData wd = serializer.read(content);
            cache.put(workflowId, wd);
            return wd;
        } catch (IllegalArgumentException e) {
            // Not found: null lets the caller decide.
            return null;
        } catch (RuntimeException e) {
            throw new RuntimeException(
                    "Failed to load workflow '" + workflowId + "' from " + resourcePath + ": " + e.getMessage(), e);
        }
    }

    @Override
    public void putWorkflowDefinition(String id, WorkflowData workflowData) {
        cache.put(id, workflowData);
    }
}
