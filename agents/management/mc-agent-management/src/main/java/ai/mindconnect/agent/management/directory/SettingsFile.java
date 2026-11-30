package ai.mindconnect.agent.management.directory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;

/**
 * One {@code settings.json}: the model settings and the tool permissions of one place — a user's
 * home or a project.
 *
 * <pre>
 * {
 *   "model": "research-model",
 *   "temperature": 0.2,
 *   "maxOutputTokens": 4000,
 *   "reasoningEffort": "low",
 *   "permissions": {
 *     "allow": ["file_read", "grep"],
 *     "ask":   ["bash"],
 *     "deny":  ["file_edit"]
 *   }
 * }
 * </pre>
 *
 * <p>A file that is not there, or is empty, says nothing. Read anew on every use, so an edit holds
 * from the next tool call on.
 */
final class SettingsFile {

    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() { };

    private final Path file;
    private final ObjectMapper json;
    private final Map<String, Object> content;

    private SettingsFile(Path file, ObjectMapper json, Map<String, Object> content) {
        this.file = file;
        this.json = json;
        this.content = content;
    }

    /** @throws IllegalStateException if the file is there but is no JSON object */
    static SettingsFile read(Path file, ObjectMapper json) {
        try {
            if (!Files.isRegularFile(file) || Files.readString(file).isBlank()) {
                return new SettingsFile(file, json, new LinkedHashMap<>());
            }
            return new SettingsFile(file, json, new LinkedHashMap<>(json.readValue(file.toFile(), JSON_OBJECT)));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the settings file " + file + ": " + e.getMessage(), e);
        }
    }

    ModelSettings modelSettings() {
        return new ModelSettings(
                content.get("model") instanceof String model ? model : null,
                content.get("temperature") instanceof Number temperature ? temperature.doubleValue() : null,
                content.get("maxOutputTokens") instanceof Number limit ? limit.intValue() : null,
                content.get("reasoningEffort") instanceof String effort ? effort : null,
                Map.of());
    }

    /** The rules of this file, the stricter word first: deny, then ask, then allow. */
    List<PermissionRule> permissionRules() {
        List<PermissionRule> rules = new ArrayList<>();
        permissions("deny").forEach(tool -> rules.add(PermissionRule.deny(tool)));
        permissions("ask").forEach(tool -> rules.add(PermissionRule.ask(tool)));
        permissions("allow").forEach(tool -> rules.add(PermissionRule.allow(tool)));
        return rules;
    }

    boolean allows(String toolName) {
        return permissions("allow").contains(toolName);
    }

    /** Adds the tool to the allow list and writes the file, creating it and its folder when needed. */
    void allow(String toolName) {
        Map<String, Object> permissions = new LinkedHashMap<>();
        if (content.get("permissions") instanceof Map<?, ?> existing) {
            existing.forEach((list, patterns) -> permissions.put(String.valueOf(list), patterns));
        }
        List<String> allowed = new ArrayList<>(permissions("allow"));
        if (!allowed.contains(toolName)) {
            allowed.add(toolName);
        }
        permissions.put("allow", allowed);
        content.put("permissions", permissions);
        try {
            Files.createDirectories(file.getParent());
            json.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), content);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write the settings file " + file, e);
        }
    }

    /** The tool names of one permission list: {@code allow}, {@code ask} or {@code deny}. */
    private List<String> permissions(String list) {
        return content.get("permissions") instanceof Map<?, ?> lists && lists.get(list) instanceof List<?> tools
                ? tools.stream().map(String::valueOf).toList()
                : List.of();
    }
}
