package ai.mindconnect.agent.tool.adapter.file;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.common.file.AtomicFiles;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tool settings as one JSON document:
 * {@code <storage>/<namespace>/system/tool-settings.json}.
 *
 * <p>The file of the namespace the scope names for the current call, like
 * every other store, so nothing above this class names the namespace.
 *
 * <p>One file rather than one per tool, because these are small and are read
 * together: every lookup wants the whole overlay, never a single entry.
 */
public final class FileToolRepository implements ToolRepository {

    private static final Logger log = LoggerFactory.getLogger(FileToolRepository.class);

    private final Path storageDir;
    private final ObjectMapper mapper;
    private final ScopeSupplier scope;

    public FileToolRepository(Path storageDir, ObjectMapper mapper, ScopeSupplier scope) {
        this.storageDir = storageDir.toAbsolutePath();
        this.mapper = mapper;
        this.scope = scope;
    }

    @Override
    public ToolSettings getSettings(String toolName) {
        return getAllSettings().getOrDefault(toolName, ToolSettings.none());
    }

    @Override
    public Map<String, ToolSettings> getAllSettings() {
        Path file = file();
        if (!Files.isRegularFile(file)) {
            return Map.of();
        }
        try {
            JsonNode root = mapper.readTree(file.toFile());
            Map<String, ToolSettings> settings = new LinkedHashMap<>();
            root.fields().forEachRemaining(entry ->
                    settings.put(entry.getKey(), read(entry.getValue())));
            // Not Map.copyOf: that returns an unordered map, and save() writes
            // this map straight back out. The document would reshuffle itself
            // on every save — against the point of a file an operator reads.
            return Collections.unmodifiableMap(settings);
        } catch (IOException | RuntimeException e) {
            // Unreadable settings must not take the tools with them: the
            // shipped state is a usable fallback, an empty catalog is not.
            log.warn("tool settings {} unusable, falling back to defaults: {}", file, e.toString());
            return Map.of();
        }
    }

    @Override
    public void save(String toolName, ToolSettings settings) {
        Map<String, ToolSettings> all = new LinkedHashMap<>(getAllSettings());
        if (settings == null || settings.isEmpty()) {
            all.remove(toolName);            // nothing to say is nothing to store
        } else {
            all.put(toolName, settings);
        }
        write(all);
    }

    @Override
    public void delete(String toolName) {
        save(toolName, null);
    }

    /**
     * The file's modification time. Two saves within the same millisecond
     * report the same version; acceptable while nothing saves in bulk.
     */
    @Override
    public long getVersion() {
        Path file = file();
        try {
            return Files.isRegularFile(file) ? Files.getLastModifiedTime(file).toMillis() : 0L;
        } catch (IOException e) {
            return 0L;
        }
    }

    private void write(Map<String, ToolSettings> all) {
        Path file = file();
        try {
            if (all.isEmpty()) {
                Files.deleteIfExists(file);   // back to the shipped state
                return;
            }
            ObjectNode root = mapper.createObjectNode();
            all.forEach((name, settings) -> root.set(name, write(settings)));
            AtomicFiles.write(file, out -> mapper.writerWithDefaultPrettyPrinter().writeValue(out, root));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write tool settings " + file, e);
        }
    }

    /** The settings file of the namespace the current call works in. */
    private Path file() {
        return storageDir.resolve(scope.namespace().value()).resolve("system").resolve("tool-settings.json");
    }

    private ObjectNode write(ToolSettings settings) {
        ObjectNode node = mapper.createObjectNode();
        if (settings.enabled() != null) {
            node.put("enabled", settings.enabled());
        }
        if (settings.description() != null && !settings.description().isBlank()) {
            node.put("description", settings.description());
        }
        if (!settings.parameterDescriptions().isEmpty()) {
            ObjectNode parameters = node.putObject("parameterDescriptions");
            settings.parameterDescriptions().forEach(parameters::put);
        }
        if (settings.usersMayAdd() != null) {
            node.put("usersMayAdd", settings.usersMayAdd());
        }
        return node;
    }

    private static ToolSettings read(JsonNode node) {
        Map<String, String> parameters = new LinkedHashMap<>();
        node.path("parameterDescriptions").fields().forEachRemaining(entry ->
                parameters.put(entry.getKey(), entry.getValue().asText()));
        return new ToolSettings(
                node.has("enabled") ? node.get("enabled").asBoolean() : null,
                node.path("description").asText(null),
                parameters,
                node.has("usersMayAdd") ? node.get("usersMayAdd").asBoolean() : null);
    }
}
