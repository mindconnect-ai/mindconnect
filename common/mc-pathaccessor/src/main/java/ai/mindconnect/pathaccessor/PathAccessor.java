package ai.mindconnect.pathaccessor;

/**
 * Reads a dot-separated path, with optional {@code [n]} indexes, from a root object.
 */
public interface PathAccessor {

    boolean supports(Object root);

    /**
     * Reads {@code path} (e.g. {@code "address.city"}) from {@code root}.
     * Segments are dot-separated.  Returns {@code null} when any segment is not found.
     */
    Object read(Object root, String path);
}
