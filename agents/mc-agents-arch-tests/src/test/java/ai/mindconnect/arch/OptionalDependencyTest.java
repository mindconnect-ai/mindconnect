package ai.mindconnect.arch;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Optional dependencies only in builder modules, starters and apps, and for build-time tools
 * (see {@link OptionalDependencyRule}): the places that take an adapter with foreign jars when the
 * program adds it, or that are the end of the line.
 */
class OptionalDependencyTest {

    /**
     * The modules of this area that declare an optional dependency although they are no builder,
     * starter or app, each with why; the list only shrinks.
     */
    private static final Map<String, String> EXCEPTION = Map.ofEntries(
            entry("mc-agent-tools-virtual-env", "Spring wiring in a library (known gap): it needs Spring only in a Spring host"),
            entry("mc-mcp-gateway-local", "Spring auto-configuration and the namespace store, taken only where the host has them"));

    @Test
    void optional_dependencies_only_in_a_builder_starter_or_app_and_the_exceptions_only_shrink() {
        OptionalDependencyRule rule = new OptionalDependencyRule(RepositoryRoot.find(), Set.of("agents"));
        assertEquals(List.of(), rule.violations(EXCEPTION), "optional dependencies outside a builder, starter or app");
    }
}
