package ai.mindconnect.agent.session.directory;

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
 *   },
 *   "projects": {
 *     "/home/ada/src/shop": {"permissions": {"allow": ["bash"]}}
 *   }
 * }
 * </pre>
 *
 * <p>A file that is not there, or is empty, says nothing. A field of the wrong type is an error
 * that names the file and the field, not a silence. Read anew on every use, so an edit holds from
 * the next tool call on.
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

    /** @throws IllegalStateException if a field has the wrong type */
    ModelSettings modelSettings() {
        Number temperature = typed(content, "temperature", Number.class, "temperature", "a number");
        Number limit = typed(content, "maxOutputTokens", Number.class, "maxOutputTokens", "a number");
        return new ModelSettings(
                typed(content, "model", String.class, "model", "a text"),
                temperature == null ? null : temperature.doubleValue(),
                limit == null ? null : limit.intValue(),
                typed(content, "reasoningEffort", String.class, "reasoningEffort", "a text"),
                Map.of());
    }

    /**
     * The tool names of one top-level permission list: {@code allow}, {@code ask} or {@code deny}
     * ({@code askEveryTime}, of files from before 0.9, is read as {@code ask}).
     */
    List<String> permissions(String list) {
        return names(content, "permissions", list);
    }

    /** The rules of the top-level permission lists, the strongest list first. */
    List<PermissionRule> rules() {
        List<PermissionRule> rules = new ArrayList<>();
        for (String list : List.of("deny", "askEveryTime", "ask", "allow")) {
            permissions(list).forEach(tool -> rules.add(rule(list, tool)));
        }
        return rules;
    }

    /** The rule one entry of a permission list stands for. */
    static PermissionRule rule(String list, String tool) {
        return switch (list) {
            case "deny" -> PermissionRule.deny(tool);
            // A list of files written before 0.9, when an ask was satisfied by a remembered approval.
            case "askEveryTime" -> PermissionRule.ask(tool);
            case "ask" -> PermissionRule.ask(tool);
            default -> PermissionRule.allow(tool);
        };
    }

    /** The tool names of one permission list of the project in {@code project}; none for {@code null}. */
    List<String> projectPermissions(String project, String list) {
        if (project == null) {
            return List.of();
        }
        Map<?, ?> projects = typed(content, "projects", Map.class, "projects", "an object");
        if (projects == null) {
            return List.of();
        }
        Map<?, ?> scoped = typed(projects, project, Map.class, "projects." + project, "an object");
        return scoped == null ? List.of() : names(scoped, "projects." + project + ".permissions", list);
    }

    /** The tool names of {@code permissions.<list>} in {@code holder}; {@code path} names the permissions object. */
    private List<String> names(Map<?, ?> holder, String path, String list) {
        Map<?, ?> permissions = typed(holder, "permissions", Map.class, path, "an object");
        if (permissions == null) {
            return List.of();
        }
        List<?> tools = typed(permissions, list, List.class, path + "." + list, "a list of tool names");
        if (tools == null) {
            return List.of();
        }
        if (!tools.stream().allMatch(String.class::isInstance)) {
            throw wrongType(path + "." + list, "a list of tool names");
        }
        return tools.stream().map(String.class::cast).toList();
    }

    /** The value of {@code key} in {@code holder}; {@code null} when it is absent or JSON null. */
    private <T> T typed(Map<?, ?> holder, String key, Class<T> type, String field, String expected) {
        Object value = holder.get(key);
        if (value == null) {
            return null;
        }
        if (!type.isInstance(value)) {
            throw wrongType(field, expected);
        }
        return type.cast(value);
    }

    private IllegalStateException wrongType(String field, String expected) {
        return new IllegalStateException("The settings file " + file + ": the field '" + field + "' must be "
                + expected);
    }
}
