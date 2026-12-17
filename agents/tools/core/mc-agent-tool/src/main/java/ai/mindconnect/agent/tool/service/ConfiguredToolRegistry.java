package ai.mindconnect.agent.tool.service;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.schema.Schema;

/**
 * A {@link ToolRegistry} with the installation's own say applied: a tool the
 * deployment switches off ({@code mindconnect.tools.disabled}) does not exist
 * here. It leaves every catalog and never resolves.
 *
 * <p>It sits beneath the operator's {@link OverlayToolRegistry}, so tool
 * settings cannot switch back on what the deployment switched off: a shared
 * server turns off {@code bash}, and no admin can undo that from a browser.
 */
public final class ConfiguredToolRegistry extends ForwardingToolRegistry {

    private final Set<String> disabled;

    private ConfiguredToolRegistry(ToolRegistry delegate, Set<String> disabled) {
        super(delegate);
        this.disabled = disabled;
    }

    /**
     * {@code delegate} without the tools {@code disabledNames} lists — tool
     * names, comma-separated, blanks ignored — or {@code delegate} itself
     * when it lists none.
     */
    public static ToolRegistry of(ToolRegistry delegate, String disabledNames) {
        Set<String> names = parse(disabledNames);
        return names.isEmpty() ? delegate : new ConfiguredToolRegistry(delegate, names);
    }

    /** The names in a comma-separated list, in order, without blanks or repeats. */
    static Set<String> parse(String disabledNames) {
        if (disabledNames == null || disabledNames.isBlank()) return Set.of();
        Set<String> names = new LinkedHashSet<>();
        for (String name : disabledNames.split(",")) {
            if (!name.isBlank()) names.add(name.strip());
        }
        return Collections.unmodifiableSet(names);
    }

    @Override
    protected Predicate<String> hidden() {
        return disabled::contains;
    }

    @Override
    public Optional<Schema> overridesSchema(String toolName) {
        return disabled.contains(toolName) ? Optional.empty() : delegate.overridesSchema(toolName);
    }
}
