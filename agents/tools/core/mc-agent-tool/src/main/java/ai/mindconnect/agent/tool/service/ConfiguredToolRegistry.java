package ai.mindconnect.agent.tool.service;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import ai.mindconnect.agent.tool.domain.ToolVariable;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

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

    /**
     * The declarations of the sources still on offer. A {@code ToolFactory}
     * this installation switched off takes its variables with it — there is
     * nothing left to fill them in for. A provider declares under its group,
     * which is no tool name, so switching off one tool of a bundle leaves the
     * bundle's credentials alone: the rest of it still needs them. Connections
     * stay untouched for the same reason.
     */
    @Override
    public List<ToolVariable> declaredVariables() {
        return delegate.declaredVariables().stream()
                .filter(variable -> !disabled.contains(variable.declaredBy()))
                .toList();
    }

    @Override
    public Map<String, Object> overridesSchema(String toolName) {
        return disabled.contains(toolName) ? Map.of() : delegate.overridesSchema(toolName);
    }
}
