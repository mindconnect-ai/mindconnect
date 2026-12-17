package ai.mindconnect.agent.tool.service;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Where a tool binding's path overrides may point: inside one area on disk, on a server the
 * namespace's own directory under the data directory.
 *
 * <p>A binding is written by whoever may edit an agent or the tool settings, and an override that
 * roots a tool — a file tool's {@code baseDir}, the directory {@code code_execute} mounts — would
 * otherwise hand the agent any directory of the host, {@code "/"} included.
 */
public final class ToolPathConfinement {

    private static final Logger log = LoggerFactory.getLogger(ToolPathConfinement.class);

    /** The overrides that root a tool on the host: a file tool's base directory, the one {@code code_execute} mounts. */
    public static final List<String> PATH_OVERRIDES = List.of(FileRootedToolProvider.BASE_DIR, "mountDir");

    private final Supplier<Path> area;

    /** @param area the directory the overrides must lie in, asked per call: it may follow the call's namespace */
    public ToolPathConfinement(Supplier<Path> area) {
        this.area = area;
    }

    /** The directory the overrides must lie in, absolute. */
    public Path area() {
        return area.get().toAbsolutePath().normalize();
    }

    /** The path overrides of {@code binding} that point outside the area, by key; empty when none does. */
    public List<String> outside(ToolBinding binding) {
        Path within = area();
        return PATH_OVERRIDES.stream()
                .filter(key -> binding.overrides().containsKey(key) && !inside(binding.overrides().get(key), within))
                .toList();
    }

    /**
     * {@code binding} without the path overrides that point outside the area — stored before the area
     * was enforced, or written past the form — each left out with a warning, so the tool falls back
     * to where it works without one.
     */
    public ToolBinding confined(ToolBinding binding) {
        List<String> refused = outside(binding);
        if (refused.isEmpty()) return binding;
        Map<String, Object> kept = new LinkedHashMap<>(binding.overrides());
        for (String key : refused) {
            log.warn("Tool '{}': override {}='{}' lies outside {} and is ignored", binding.name(), key,
                    kept.remove(key), area());
        }
        return binding.withOverrides(kept);
    }

    /** Whether an override names a directory inside {@code area}; blank names none, so nothing is refused. */
    static boolean inside(Object value, Path area) {
        if (value == null || value instanceof String text && text.isBlank()) return true;
        if (!(value instanceof String text)) return false;
        String path = text.strip();
        if (path.equals("~") || path.startsWith("~/")) {
            path = System.getProperty("user.home") + path.substring(1);
        }
        try {
            return Path.of(path).toAbsolutePath().normalize().startsWith(area);
        } catch (InvalidPathException e) {
            return false;
        }
    }
}
