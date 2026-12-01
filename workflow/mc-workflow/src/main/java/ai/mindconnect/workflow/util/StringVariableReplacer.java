package ai.mindconnect.workflow.util;

import ai.mindconnect.pathaccessor.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Resolves {@code ${varName}} and {@code ${varName.path}} placeholders in strings.
 *
 * <p>The no-arg constructor registers the map, bean and record accessors;
 * {@code addPathAccessor} appends further {@link PathAccessor} implementations.
 * When no accessor matches, the full key is looked up flat, for variable names
 * that contain dots.
 */
public class StringVariableReplacer {

    private final List<PathAccessor> pathAccessors = new ArrayList<>();

    public StringVariableReplacer() {
        pathAccessors.add(new MapPathAccessor());
        pathAccessors.add(new BeanPathAccessor());
        pathAccessors.add(new RecordPathAccessor());
    }

    /** Accessors are tried in registration order; the first matching one wins. */
    public void addPathAccessor(PathAccessor accessor) {
        pathAccessors.add(accessor);
    }

    public List<PathAccessor> getPathAccessors() {
        return pathAccessors;
    }

    /** Unknown placeholders are left as they are. */
    public String replaceVars(String input, Function<String, Object> getVariableValue) {
        if (input == null || !input.contains("${")) return input;

        StringBuilder result = new StringBuilder(input);
        int start = result.indexOf("${", 0);

        while (start != -1) {
            int end = result.indexOf("}", start);
            if (end == -1) break;

            String placeholder = result.substring(start + 2, end);
            Object value = resolve(placeholder, getVariableValue);

            if (value != null) {
                String replacement = stringify(value);
                result.replace(start, end + 1, replacement);
                start = result.indexOf("${", start + replacement.length());
            } else {
                start = result.indexOf("${", end + 1);
            }
        }
        return result.toString();
    }

    /** The resolved placeholders and their values; the input is not modified. */
    public Map<String, String> resolveVars(String input, Function<String, Object> getVariableValue) {
        Map<String, String> map = new LinkedHashMap<>();
        if (input == null) return map;

        int start = input.indexOf("${", 0);
        while (start != -1) {
            int end = input.indexOf("}", start);
            if (end == -1) break;

            String placeholder = input.substring(start + 2, end);
            Object value = resolve(placeholder, getVariableValue);
            if (value != null) {
                map.put(placeholder, stringify(value));
            }
            start = input.indexOf("${", end + 1);
        }
        return map;
    }

    private Object resolve(String placeholder, Function<String, Object> getVariableValue) {
        int dotIndex = placeholder.indexOf('.');
        String firstPart = dotIndex == -1 ? placeholder : placeholder.substring(0, dotIndex);
        String remainder = dotIndex == -1 ? null : placeholder.substring(dotIndex + 1);

        // The root segment may carry an index, e.g. "tags[1]"
        PathSegment rootSeg = PathSegment.parse(firstPart);
        Object root = getVariableValue.apply(rootSeg.name);

        root = rootSeg.applyIndex(root);

        if (remainder == null) {
            return root;
        }

        if (root != null) {
            for (PathAccessor accessor : pathAccessors) {
                if (accessor.supports(root)) {
                    return accessor.read(root, remainder);
                }
            }
        }

        return getVariableValue.apply(placeholder);
    }

    private static String stringify(Object value) {
        return value.toString();
    }
}
