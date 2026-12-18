package ai.mindconnect.pathaccessor;

import java.util.Map;

/**
 * A {@link PathAccessor} that traverses nested {@link Map} structures, such as parsed JSON objects.
 *
 * <p>Supports indexed access on {@link java.util.List} and array values:
 * {@code ${order.items[0].name}} reads the {@code name} property of the first
 * element of the {@code items} list stored under the {@code order} map key.
 */
public class MapPathAccessor implements PathAccessor {

    @Override
    public boolean supports(Object root) {
        return root instanceof Map;
    }

    @Override
    public Object read(Object root, String path) {
        return PathSegment.walk(root, path, (value, name) -> null);
    }
}
