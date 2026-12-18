package ai.mindconnect.workflow.jackson;

import ai.mindconnect.workflow.domain.WorkflowData;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads and writes {@link WorkflowData} definitions as JSON.
 *
 * <pre>{@code
 * JacksonWorkflowSerializer serializer = new JacksonWorkflowSerializer(
 *         WorkflowObjectMapperFactory.create(json));
 * WorkflowData wd = serializer.read(path);
 * String json = serializer.write(wd);
 * }</pre>
 */
@RequiredArgsConstructor
public class JacksonWorkflowSerializer {

    private final ObjectMapper mapper;

    @SneakyThrows
    public WorkflowData read(String json) {
        return mapper.readValue(json, WorkflowData.class);
    }

    @SneakyThrows
    public WorkflowData read(Path path) {
        return mapper.readValue(path.toFile(), WorkflowData.class);
    }

    @SneakyThrows
    public WorkflowData read(InputStream is) {
        return mapper.readValue(is, WorkflowData.class);
    }

    /**
     * @param resourcePath classpath-relative path, e.g. {@code /workflows/my_flow.json}
     */
    @SneakyThrows
    public WorkflowData readFromClasspath(String resourcePath) {
        try (InputStream is = JacksonWorkflowSerializer.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new IllegalArgumentException("Classpath resource not found: " + resourcePath);
            }
            return mapper.readValue(is, WorkflowData.class);
        }
    }

    @SneakyThrows
    public String write(WorkflowData workflowData) {
        return mapper.writeValueAsString(workflowData);
    }

    /** Creates parent directories as needed. */
    @SneakyThrows
    public void write(WorkflowData workflowData, Path path) {
        Files.createDirectories(path.getParent());
        String json = mapper.writeValueAsString(workflowData);
        Files.writeString(path, json, StandardCharsets.UTF_8);
    }
}
