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
            entry("mc-workflow-persistence-pg", "Spring auto-configuration and the HikariCP pool, taken only in a Spring host"),
            entry("mc-workflow-admin-rest", "OpenAPI annotations, present only where the app documents its API"));

    @Test
    void optional_dependencies_only_in_a_builder_starter_or_app_and_the_exceptions_only_shrink() {
        OptionalDependencyRule rule = new OptionalDependencyRule(RepositoryRoot.find(), Set.of("workflow"));
        assertEquals(List.of(), rule.violations(EXCEPTION), "optional dependencies outside a builder, starter or app");
    }
}
